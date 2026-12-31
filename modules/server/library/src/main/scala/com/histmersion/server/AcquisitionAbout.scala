package com.histmersion
package server

import api.settings.instance.About
import domain.automation.subjects.Autopilot
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.acquisition.{CoreQuota, Recheck, Rechecking, UpstreamQuotaService, Verdict}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.Job
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class AcquisitionAbout(
    rechecking: Rechecking,
    quotas: UpstreamQuotaService,
    limits: Live[CoreQuota.Limits],
    settings: Live[Recheck.Settings],
    schedule: Live[Recheck.Schedule],
    verdicts: Live[Verdict.Settings]
) extends SharedCapability:
  def inspect()(using Granted.LibraryRead): Either[Problems, About.Inspections] =
    if schedule.current.enabled == Autopilot.Enabled(literal = false) then
      quotas.state().map(quota => About.Inspections(Some(disabled), Vector(upstream(quota))))
    else
      for
        status <- rechecking.inspect()
        quota <- quotas.state()
      yield About.Inspections(Some(enabled(status)), Vector(upstream(quota)))

  private def disabled: About.Recheck =
    val none = About.Jobs.Count(0)
    About.Recheck(
      closedWeek = none,
      due = none,
      enabled = About.Enabled.lift.carried(schedule.current.enabled),
      everyDays = About.Amount(0L),
      fetchedToday = none,
      fetchedWeek = none,
      job = rechecking.running.map(AcquisitionAbout.Text.job),
      nextPass = None,
      note = None,
      perDay = none,
      triedToday = none,
      withDoi = none
    )

  private def enabled(status: Recheck.Inspection): About.Recheck =
    About.Recheck(
      closedWeek = About.Jobs.Count.lift.carried(status.closedWeek),
      due = About.Jobs.Count.lift.carried(status.plan.due),
      enabled = About.Enabled.lift.carried(schedule.current.enabled),
      everyDays = About.Amount.days(verdicts.current.every),
      fetchedToday = About.Jobs.Count.lift.carried(status.fetchedToday),
      fetchedWeek = About.Jobs.Count.lift.carried(status.fetchedWeek),
      job = status.job.map(AcquisitionAbout.Text.job),
      nextPass = AcquisitionAbout.Text.next(status),
      note = if status.draining == Autopilot.Draining(literal = true) then
        Some(About.Text("held while the autopilot drains"))
      else if schedule.current.managers == Autopilot.Enabled(literal = false) then
        Some(About.Text("it runs on the managers' tick, which is not running on this server"))
      else None,
      perDay = About.Jobs.Count.lift.carried(settings.current.perDay),
      triedToday = About.Jobs.Count.lift.carried(status.triedToday),
      withDoi = About.Jobs.Count.lift.carried(status.plan.withDoi)
    )

  private def upstream(quota: CoreQuota.State): About.Upstream =
    val current = limits.current
    About.Upstream(
      blockedUntil = quota.block.map(b => About.At.lift.carried(b.until)),
      blockedWhy = quota.block.map(b => About.Text.lift.carried(b.why)),
      dailyTokens = About.Amount.lift.carried(current.dailyTokens),
      day = quota.day,
      lookupTokens = About.Amount.lift.carried(quota.lookupTokens),
      observedAt = quota.window.map(w => About.At.lift.carried(w.at)),
      perMinute = About.Amount.lift.carried(current.perMinute),
      rateLimit = quota.window.flatMap(_.limit).map(About.Amount.lift.carried(_)),
      rateRemaining = quota.window.flatMap(_.remaining).map(About.Amount.lift.carried(_)),
      searchDailyTokens = About.Amount.lift.carried(current.searchDailyTokens),
      searchTokens = About.Amount.lift.carried(quota.searchTokens),
      upstream = About.Text("core")
    )

object AcquisitionAbout:
  private object Text extends Newtype[String, Pure]:
    def job(job: Job): About.Text =
      val text: T = carry(s"job ${job.id.toString} running: ${job.progress.fold("starting")(_.toString)}")
      About.Text.lift.carried(text)
    def next(status: Recheck.Inspection): Option[About.Text] =
      val text: Option[T] = if status.plan.due == Recheck.Count(0) then
        status.next.map(at => carry(s"when the next item falls due, ${About.At.lift.carried(at).shown}"))
      else if status.plan.allowance == Recheck.Count(0) then
        Some(carry("tomorrow (UTC): today's tries or the re-check's share of the allowance are spent"))
      else
        Some(
          status.next.fold(carry("at the next managers' tick"))(at => carry(s"at ${About.At.lift.carried(at).shown}"))
        )
      text.map(About.Text.lift.carried(_))
