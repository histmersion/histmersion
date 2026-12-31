package com.histmersion
package server

import domain.library.acquisition.{CoreQuota, UpstreamQuotaService}
import plugin.api.{Http, Plugin, UpstreamBudget}
import util.runtime.{Live, Serial}

import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean

final class CoreBudget(
    service: UpstreamQuotaService,
    limits: Live[CoreQuota.Limits],
    clock: Clock,
    pause: Serial.Pause
) extends UpstreamBudget
    with CoreQuota.Access:
  private val healthy = AtomicBoolean(true)
  def search(): CoreQuota.Admission = take(UpstreamBudget.Purpose.Search) match
    case Right(_) => CoreQuota.Admission.Allowed
    case Left(_)  => CoreQuota.Admission.Withheld

  def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] =
    if !healthy.get() then Left(Plugin.Failure.Unreachable)
    else
      service.reserve(
        limits.current,
        purpose match
          case UpstreamBudget.Purpose.Lookup   => CoreQuota.Purpose.Lookup
          case UpstreamBudget.Purpose.Search   => CoreQuota.Purpose.Search
          case UpstreamBudget.Purpose.Download => CoreQuota.Purpose.Download
      ) match
        case Left(_)              => Left(Plugin.Failure.Unreachable)
        case Right(Left(refusal)) => Left(CoreBudget.refused(refusal, clock))
        case Right(Right(delay))  =>
          pause.await(delay)
          Right(())

  def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit =
    val reply = answer match
      case Right(response) =>
        CoreQuota.Reply.Answered(
          response.headers.map((name, text) =>
            CoreQuota.HeaderName.lift.rewrapped(name) -> CoreQuota.HeaderValue.lift.rewrapped(text)
          )
        )
      case Left(Plugin.Failure.RateLimited(retry, headers)) =>
        CoreQuota.Reply.Throttled(
          retry.map(CoreBudget.retry),
          headers.map((name, text) =>
            CoreQuota.HeaderName.lift.rewrapped(name) -> CoreQuota.HeaderValue.lift.rewrapped(text)
          )
        )
      case Left(_) => CoreQuota.Reply.Failed
    observe(reply)

  def observe(reply: CoreQuota.Reply): Unit =
    if service.observe(limits.current, reply).isLeft then healthy.set(false)

object CoreBudget:
  final class Lender(
      service: UpstreamQuotaService,
      limits: Live[CoreQuota.Limits],
      clock: Clock,
      pause: Serial.Pause
  ) extends UpstreamBudget.Lender:
    private val core: CoreBudget = CoreBudget(service, limits, clock, pause)

    def searching: CoreQuota.Access = core

    def budget(upstream: UpstreamBudget.Upstream): UpstreamBudget =
      if upstream == UpstreamBudget.Upstream("core") then core else UpstreamBudget.withheld

  private[server] def retry(seconds: Plugin.Failure.Seconds): CoreQuota.HeaderValue =
    CoreQuota.HeaderValue.delay(CoreQuota.Seconds.lift.rewrapped(seconds).duration)

  private[server] def refused(refusal: CoreQuota.Refusal, clock: Clock): Plugin.Failure =
    val delay = refusal match
      case CoreQuota.Refusal.Blocked(until)     => CoreQuota.Time.remaining(until, clock)
      case CoreQuota.Refusal.Daily(until)       => CoreQuota.Time.remaining(until, clock)
      case CoreQuota.Refusal.SearchDaily(until) => CoreQuota.Time.remaining(until, clock)
      case CoreQuota.Refusal.Paced(delay)       => delay
    Plugin.Failure.RateLimited(Some(Plugin.Failure.Seconds.lift.rewrapped(CoreQuota.Seconds.rounded(delay))))
