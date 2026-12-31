package com.histmersion
package server

import domain.library.acquisition.{CoreQuota, UpstreamQuotaService}
import plugin.api.{Http, Plugin, UpstreamBudget}
import util.database.SharedState
import util.runtime.{Live, Serial}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class CoreBudgetSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)
  private def limits: CoreQuota.Limits = CoreQuota.Limits(
    perMinute = CoreQuota.Count(1L),
    dailyTokens = CoreQuota.Count(3L),
    searchDailyTokens = CoreQuota.Count(1L),
    lookupCost = CoreQuota.Count(1L),
    searchCost = CoreQuota.Count(1L),
    exhaustedPause = Duration.ofSeconds(60L),
    maxWait = Duration.ofSeconds(60L)
  )

  test("the plugin's lookup and a host search share reservations across a limits reload and lender replacement"):
    val persisted = SharedState(Option.empty[CoreQuota.State])
    val service = UpstreamQuotaService.InMemory(persisted, clock)
    val live = AtomicReference(limits)
    val settings = new Live[CoreQuota.Limits]:
      def current: CoreQuota.Limits = live.get()
    val waits = AtomicReference(Vector.empty[Duration])
    val pause = new Serial.Pause:
      def await(duration: Duration): Unit =
        val _ = waits.updateAndGet(_ :+ duration)
    val first = CoreBudget(service, settings, clock, pause)
    assertEquals(first.take(UpstreamBudget.Purpose.Lookup), Right(()))
    assert(service.reserve(settings.current, CoreQuota.Purpose.Search).exists(_.isRight))
    live.set(limits.modify(_.perMinute).setTo(CoreQuota.Count(20L)))
    val replacement = CoreBudget(service, settings, clock, pause)
    assertEquals(replacement.take(UpstreamBudget.Purpose.Download), Right(()))
    assert(replacement.take(UpstreamBudget.Purpose.Lookup).isLeft)
    assertEquals(waits.get(), Vector(Duration.ZERO, Duration.ZERO))
    assertEquals(service.state().map(_.lookupTokens), Right(CoreQuota.Count(2L)))
    assertEquals(service.state().map(_.searchTokens), Right(CoreQuota.Count(1L)))

  test("HTTP date Retry-After and CORE's rate headers on a throttled failure are persisted before the next request"):
    val persisted = SharedState(Option.empty[CoreQuota.State])
    val service = UpstreamQuotaService.InMemory(persisted, clock)
    val core = CoreBudget(service, Live.fixed(limits), clock, Serial.Pause.waiting)
    core.observe(
      Left(
        Plugin.Failure.RateLimited(
          None,
          Map(
            Http.Header.Name("retry-after") -> Http.Header.Value.Text("Sat, 05 Dec 2026 12:02:00 GMT"),
            Http.Header.Name("x-ratelimit-limit") -> Http.Header.Value.Text("10"),
            Http.Header.Name("x-ratelimit-remaining") -> Http.Header.Value.Text("0")
          )
        )
      )
    )
    val restarted = UpstreamQuotaService.InMemory(persisted, clock)
    val replacement = CoreBudget(restarted, Live.fixed(limits), clock, Serial.Pause.waiting)
    assertEquals(
      replacement.take(UpstreamBudget.Purpose.Lookup),
      Left(Plugin.Failure.RateLimited(Some(Plugin.Failure.Seconds(120L))))
    )
    assertEquals(restarted.state().map(_.window.flatMap(_.limit)), Right(Some(CoreQuota.Count(10L))))

  test("the lender returns one budget across callers"):
    val service = UpstreamQuotaService.InMemory(SharedState(Option.empty[CoreQuota.State]), clock)
    val lender = CoreBudget.Lender(service, Live.fixed(limits), clock, Serial.Pause.waiting)
    assert(lender.budget(UpstreamBudget.Upstream("core")) eq lender.budget(UpstreamBudget.Upstream("core")))
    assert(lender.searching eq lender.budget(UpstreamBudget.Upstream("core")))
    assertEquals(lender.searching.search(), CoreQuota.Admission.Allowed)
    assertEquals(service.state().map(_.searchTokens), Right(CoreQuota.Count(1L)))
    lender.searching.observe(CoreQuota.Reply.Throttled(Some(CoreQuota.HeaderValue("60"))))
    assertEquals(lender.searching.search(), CoreQuota.Admission.Withheld)
