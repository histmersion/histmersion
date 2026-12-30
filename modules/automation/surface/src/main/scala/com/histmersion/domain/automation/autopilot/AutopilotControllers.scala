package com.histmersion
package domain.automation.autopilot

import api.automation.autopilot.AutopilotInfo
import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{Approval, Autopilot}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.{Savepoints, SharedTransactor}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit
import java.util.Locale

final class AutopilotControllers(
    autopilot: AutopilotService,
    managers: ManagerService,
    approvals: ApprovalService,
    goals: CheckedDecisions.Goals,
    progress: AutopilotProgress.Goals,
    ingests: AutopilotControllers.Ingests,
    settings: Live[AutopilotControllers.Settings],
    clock: Clock,
    transaction: SharedTransactor & Savepoints
):
  import AutopilotControllers.*

  def shown: Either[Problems, AutopilotInfo] =
    val today = Moments.dayStart(clock)
    for
      record <- autopilot.current
      records <- approvals.pending(ApprovalService.At.lift.carried(today))
      unfinished <- goals.unfinished
      facts <- progress.facts
      listed <- managers.listed
      paced <- managers.pace(AutopilotProgress.since(Manager.Time.at(clock)))
      ingested <- ingests.today
    yield info(
      record,
      records,
      unfinished,
      settings.current,
      today,
      AutopilotProgress.rows(facts, listed, paced, records).map(goalProgress),
      ingested
    )

  def chosen(asked: AutopilotInfo.Choice): Either[Problems, AutopilotInfo] =
    for
      mode <- modeOf(asked.mode)
      by = Words.by(asked.by)
      _ <- transaction.atomically(switched(mode, by))
      answer <- shown
    yield answer

  private def switched(
      mode: AutopilotService.Mode,
      by: AutopilotService.By
  ): Either[Problems, AutopilotService.Record] =
    autopilot.current.flatMap { before =>
      mode match
        case AutopilotService.Mode.Pause =>
          paused
            .flatMap(ids => moved(ids, from = Manager.State.Active, to = Manager.State.Paused).map(_ => ids))
            .flatMap(ids => autopilot.switched(mode, ids, by))
        case AutopilotService.Mode.Working | AutopilotService.Mode.Finish =>
          moved(before.paused, from = Manager.State.Paused, to = Manager.State.Active)
            .flatMap(_ => autopilot.switched(mode, Vector.empty, by))
    }

  private def paused: Either[Problems, Vector[Manager.Id]] =
    managers.listed.map(found => AutopilotPolicy.toPause(found.map(Rows.of)))

  private def moved(ids: Vector[Manager.Id], from: Manager.State, to: Manager.State): Either[Problems, Unit] =
    ids.foldLeft[Either[Problems, Unit]](Right(()))((done, id) =>
      done.flatMap(_ =>
        transaction
          .attempt(managers.moved(id, expected = from, to = to, pauseRuns = Manager.PauseRuns(literal = false)))
          .flatMap {
            case Right(_)                                                                          => Right(())
            case Left(problems) if problems.toVector.forall(AutopilotControllers.settledElsewhere) => Right(())
            case Left(problems)                                                                    => Left(problems)
          }
      )
    )

object AutopilotControllers:
  final case class Ingested(today: Autopilot.Count, cap: Autopilot.Count, backlog: Autopilot.Count)

  trait Ingests:
    def today: Either[Problems, Ingested]

  object Ingests:
    def none: Ingests = new Ingests:
      def today: Either[Problems, Ingested] = Right(
        Ingested(Autopilot.Count(0), Autopilot.Count(0), Autopilot.Count(0))
      )

  final case class Settings(rules: CheckedDecisions.Rules, digestHour: AutopilotPolicy.Hour) derives CanEqual

  def goalPlansWait(unfinished: AutopilotPolicy.Count, most: AutopilotPolicy.Count): Option[AutopilotInfo.Text] =
    AutopilotPolicy.goalPlans(unfinished = unfinished, most = most) match
      case AutopilotPolicy.GoalPlans.Offered => None
      case AutopilotPolicy.GoalPlans.Wait    =>
        Some(Words.goalPlans(AutopilotPolicy.GoalPlans.Wait, unfinished = unfinished, most = most))

  enum Refused extends Problem derives CanEqual:
    case UnknownMode(asked: AutopilotInfo.Mode)

    def outcome: Outcome = Outcome.Usage

  private def settledElsewhere(problem: Problem): Boolean =
    problem.outcome == Outcome.Conflict || problem.outcome == Outcome.NotFound

  private object Rows:
    def of(manager: Manager): AutopilotPolicy.ManagerRow = AutopilotPolicy.ManagerRow(
      id = manager.id,
      kind = manager.kind,
      goal = manager.goal,
      state = manager.state,
      cron = manager.cron,
      ingest = None,
      planItem = AutopilotPolicy.PlanItem.Missing,
      extendMinNew = None
    )

  private def modeOf(asked: AutopilotInfo.Mode): Either[Problems, AutopilotService.Mode] =
    Words.wire(asked) match
      case "working" => Right(AutopilotService.Mode.Working)
      case "finish"  => Right(AutopilotService.Mode.Finish)
      case "pause"   => Right(AutopilotService.Mode.Pause)
      case _         => Left(NonEmptyVector.one(Refused.UnknownMode(asked)))

  private def info(
      record: AutopilotService.Record,
      records: Vector[ApprovalService.Record],
      unfinished: AutopilotPolicy.Count,
      settings: Settings,
      since: Moments.T,
      goals: Vector[AutopilotInfo.GoalProgress],
      ingested: Ingested
  ): AutopilotInfo =
    val rules = settings.rules
    AutopilotInfo(
      mode = Words.mode(record.mode),
      changedBy = record.changed.map(change => Words.text(change.by)),
      changedAt = record.changed.map(change => Words.at(change.at)),
      drainSince = record.drain.map(change => Words.at(change.at)),
      drainedAt = record.drained.map(Words.at),
      paused = record.paused.map(Words.text(_)),
      cadences = Vector(
        "ensure" -> record.cadences.ensure,
        "backup" -> record.cadences.backup,
        "lint" -> record.cadences.lint,
        "digest" -> record.cadences.digest
      ).map((name, last) => AutopilotInfo.Cadence(Words.named(name), last.map(Words.at))),
      decisions = Vector(
        CheckedDecisions.articlePlan -> rules.plan,
        CheckedDecisions.goalPlan -> rules.goal,
        CheckedDecisions.articlePublish -> rules.publish
      ).map((kind, decisions) => decided(kind, decisions, records, since)),
      goalPlans = Words.goalPlans(
        AutopilotPolicy.goalPlans(unfinished = unfinished, most = rules.unfinished),
        unfinished = unfinished,
        most = rules.unfinished
      ),
      digestHour = Words.hour(settings.digestHour),
      goals = goals,
      ingests = AutopilotInfo.Ingests(
        today = AutopilotInfo.Count.lift.rewrapped(ingested.today),
        cap = AutopilotInfo.Count.lift.rewrapped(ingested.cap),
        backlog = AutopilotInfo.Count.lift.rewrapped(ingested.backlog)
      )
    )

  private def goalProgress(row: AutopilotProgress.Row): AutopilotInfo.GoalProgress =
    AutopilotInfo.GoalProgress(
      slug = Words.text(row.slug),
      title = Words.text(row.title),
      stage = Words.text(row.stage.wire),
      parent = row.parent.map(Words.text(_)),
      managers = row.managers.map(manager =>
        AutopilotInfo.ManagerBrief(Words.text(manager.id), Words.text(manager.kind), Words.text(manager.state.wire))
      ),
      sources = Words.progress(row.sources),
      articles = Words.progress(row.articles),
      openApprovals = Words.progress(row.openApprovals),
      lastActivity = row.lastActivity.map(Words.moment),
      doneLastWeek = Words.progress(row.doneLastWeek),
      open = Words.progress(row.open),
      etaDays = row.eta.map(days => AutopilotInfo.Count.lift.carried(days))
    )

  private def decided(
      kind: Approval.Kind,
      decisions: AutoDecisions,
      records: Vector[ApprovalService.Record],
      since: Moments.T
  ): AutopilotInfo.Decisions =
    val open = records.count(found => found.state == DecisionState.Open && found.proposed.kind == kind)
    val today = records.count(found =>
      found.proposed.kind == kind && CheckedDecisions.automatic(found) &&
        found.decided.exists(at => Moments.since(at, since))
    )
    AutopilotInfo.Decisions(
      kind = Words.text(kind),
      mode = Words.decisionMode(decisions.mode),
      perDay = Words.count(decisions.perDay),
      capToday = Words.count(decisions.cap(Words.decisions(open))),
      open = Words.number(open),
      decidedToday = Words.number(today)
    )

  private object Words extends Newtype[String, Pure]:
    private[AutopilotControllers] def wire(asked: AutopilotInfo.Mode): String =
      unwrap(lift.carried(asked)).trim.toLowerCase(Locale.ROOT)
    private[AutopilotControllers] def by(asked: Option[AutopilotInfo.Text]): AutopilotService.By =
      AutopilotService.By.lift.carried(
        carry(asked.map(text => unwrap(lift.carried(text)).trim).filter(_.nonEmpty).getOrElse("person"))
      )
    private[AutopilotControllers] def mode(mode: AutopilotService.Mode): AutopilotInfo.Mode =
      AutopilotInfo.Mode.lift.carried(carry(mode match
        case AutopilotService.Mode.Working => "working"
        case AutopilotService.Mode.Finish  => "finish"
        case AutopilotService.Mode.Pause   => "pause"))
    private[AutopilotControllers] def decisionMode(mode: AutoDecisions.Mode): AutopilotInfo.Mode =
      AutopilotInfo.Mode.lift.carried(carry(mode match
        case AutoDecisions.Mode.Manual    => "manual"
        case AutoDecisions.Mode.Automatic => "checked"))
    private[AutopilotControllers] def text[A](value: A)(using
        source: Newtype.Lift[A, String, Pure]
    ): AutopilotInfo.Text =
      AutopilotInfo.Text.lift.carried(lift.carried(value))
    private[AutopilotControllers] def named(name: String): AutopilotInfo.Text =
      AutopilotInfo.Text.lift.carried(carry(name))
    private[AutopilotControllers] def at(at: AutopilotService.At): AutopilotInfo.At =
      AutopilotInfo.At.lift.carried(carry(Moments.raw(at).toString))
    private[AutopilotControllers] def goalPlans(
        plans: AutopilotPolicy.GoalPlans,
        unfinished: AutopilotPolicy.Count,
        most: AutopilotPolicy.Count
    ): AutopilotInfo.Text = AutopilotInfo.Text.lift.carried(carry(plans match
      case AutopilotPolicy.GoalPlans.Offered => "decided by code within their caps"
      case AutopilotPolicy.GoalPlans.Wait    =>
        s"waiting: ${unfinished.shown} goals with an approved plan are unfinished (the limit is ${most.shown})"))
    private[AutopilotControllers] def count(count: AutoDecisions.Count): AutopilotInfo.Count =
      AutopilotInfo.Count.lift.carried(count)
    private[AutopilotControllers] def decisions(count: Int): AutoDecisions.Count =
      AutoDecisions.Count.lift.carried(Numbers.of(count))
    private[AutopilotControllers] def number(count: Int): AutopilotInfo.Count =
      AutopilotInfo.Count.lift.carried(Numbers.of(count))
    private[AutopilotControllers] def hour(hour: AutopilotPolicy.Hour): AutopilotInfo.Count =
      AutopilotInfo.Count.lift.carried(hour)
    private[AutopilotControllers] def progress(count: AutopilotPolicy.Count): AutopilotInfo.Count =
      AutopilotInfo.Count.lift.carried(count)
    private[AutopilotControllers] def moment(at: Manager.Time): AutopilotInfo.At =
      AutopilotInfo.At.lift.carried(carry(Moments.instant(at).toString))

  private object Numbers extends Newtype[Int, Pure]:
    private[AutopilotControllers] def of(count: Int): T = carry(count)

  private object Moments extends Newtype[Instant, Pure]:
    private[AutopilotControllers] def raw(at: AutopilotService.At): Instant = unwrap(lift.carried(at))
    private[AutopilotControllers] def instant(at: Manager.Time): Instant = unwrap(lift.carried(at))
    private[AutopilotControllers] def dayStart(clock: Clock): T = carry(clock.instant().truncatedTo(ChronoUnit.DAYS))
    private[AutopilotControllers] def since(at: ApprovalService.At, start: T): Boolean =
      !unwrap(lift.carried(at)).isBefore(unwrap(start))
