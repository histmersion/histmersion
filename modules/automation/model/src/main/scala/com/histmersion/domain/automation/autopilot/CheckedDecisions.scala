package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.focus.GoalFocus
import domain.automation.managers.Manager
import domain.automation.subjects.Approval
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedTransactor
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

final class CheckedDecisions(
    transaction: SharedTransactor,
    approvals: ApprovalService,
    facts: CheckedDecisions.Facts,
    goals: CheckedDecisions.Goals,
    owners: CheckedDecisions.Owners,
    effects: ApprovalService.Effects,
    clock: Clock
):
  def sweep(rules: CheckedDecisions.Rules, drain: AutoDecisions.Drainage, recording: CheckedDecisions.Records)(using
      Granted[Permission.ResearchWrite],
      Creator
  ): Either[Problems, Vector[CheckedDecisions.Outcome]] =
    for
      records <- approvals.snapshot
      unfinished <- goals.unfinished
      plans = AutopilotPolicy.goalPlans(unfinished = unfinished, most = rules.unfinished)
      open = records.filter(record =>
        record.state == DecisionState.Open && CheckedDecisions.checked(record.proposed.kind) &&
          !(plans == AutopilotPolicy.GoalPlans.Wait && record.proposed.kind == CheckedDecisions.goalPlan)
      )
      standings <- goals.standings(open)
    yield CheckedDecisions
      .ordered(open, standings)
      .take(AutopilotPolicy.Count.counted(rules.most))
      .map(record =>
        transaction
          .atomically(
            decided(record.id, rules, drain).flatMap(outcome => recording.recorded(outcome).map(_ => outcome))
          )
          .fold(problems => CheckedDecisions.Outcome.Failed(record.id, problems), identity)
      )

  private def decided(id: Approval.Id, rules: CheckedDecisions.Rules, drain: AutoDecisions.Drainage)(using
      Granted[Permission.ResearchWrite],
      Creator
  ): Either[Problems, CheckedDecisions.Outcome] =
    approvals.found(id).flatMap { record =>
      if record.state != DecisionState.Open then Right(CheckedDecisions.Outcome.Gone(id))
      else
        for
          records <- approvals.snapshot
          owner <- owners.of(record)
          verdict <- judged(record, records, CheckedDecisions.Rules.owned(rules, owner), drain)
          outcome <- verdict.decision match
            case None           => Right(CheckedDecisions.Outcome.Waits(record, verdict))
            case Some(decision) =>
              approvals
                .decide(id, decision, verdict.note)(effects)
                .map(settled => CheckedDecisions.Outcome.Decided(settled, verdict))
        yield outcome
    }

  private def judged(
      record: ApprovalService.Record,
      records: Vector[ApprovalService.Record],
      rules: CheckedDecisions.Rules,
      drain: AutoDecisions.Drainage
  ): Either[Problems, Ruling] =
    val kind = record.proposed.kind
    val backlog = AutopilotPolicy.Count.size(
      records.filter(other => other.state == DecisionState.Open && other.proposed.kind == kind)
    )
    val since = CheckedDecisions.Moment.dayStart(clock)
    val decidedToday = records.filter(other =>
      other.proposed.kind == kind && CheckedDecisions.automatic(other) &&
        other.decided.exists(at => !CheckedDecisions.Moment.before(at, since))
    )
    if kind == CheckedDecisions.articlePlan then
      val sameArea = decidedToday.filter(_.proposed.subject == record.proposed.subject)
      sameArea
        .foldLeft[Either[Problems, Int]](Right(0))((total, other) =>
          total.flatMap(sum =>
            facts.plan(other).map(found => sum + found.fold(0)(plan => AutopilotPolicy.Count.counted(plan.size)))
          )
        )
        .flatMap { articles =>
          val today = AutopilotPolicy.Count.of(articles)
          gated(rules.plan, drain, today = today, backlog = backlog).fold(
            facts
              .plan(record)
              .map(
                _.fold(Ruling.Leave(Ruling.Held.Unreadable))(_.verdict(today = today, cap = capOf(rules.plan, backlog)))
              )
          )(Right(_))
        }
    else if kind == CheckedDecisions.goalPlan then
      val today = AutopilotPolicy.Count.size(decidedToday)
      gated(rules.goal, drain, today = today, backlog = backlog).fold(
        goals
          .goalPlan(record)
          .map(
            _.fold(Ruling.Leave(Ruling.Held.Unreadable))(
              _.verdict(
                deepest = rules.deepest,
                today = today,
                cap = capOf(rules.goal, backlog),
                mostOpen = rules.openSubGoals
              )
            )
          )
      )(Right(_))
    else
      val today = AutopilotPolicy.Count.size(decidedToday)
      gated(rules.publish, drain, today = today, backlog = backlog).fold(
        facts
          .publish(record)
          .map(
            _.fold(Ruling.Leave(Ruling.Held.Unreadable))(_.verdict(today = today, cap = capOf(rules.publish, backlog)))
          )
      )(Right(_))

  private def capOf(rules: AutoDecisions, backlog: AutopilotPolicy.Count): AutopilotPolicy.Count =
    AutopilotPolicy.Count.lift.rewrapped(rules.cap(AutoDecisions.Count.lift.rewrapped(backlog)))

  private def gated(
      rules: AutoDecisions,
      drain: AutoDecisions.Drainage,
      today: AutopilotPolicy.Count,
      backlog: AutopilotPolicy.Count
  ): Option[Ruling] =
    rules.verdict(
      AutoDecisions.Authority.Held,
      drain,
      decidedToday = AutoDecisions.Count.lift.rewrapped(today),
      backlog = AutoDecisions.Count.lift.rewrapped(backlog)
    ) match
      case AutoDecisions.Verdict.Decide                                    => None
      case AutoDecisions.Verdict.Leave(AutoDecisions.Reason.CapReached(_)) => None
      case AutoDecisions.Verdict.Leave(reason) => Some(Ruling.Leave(Ruling.Held.Gate(reason)))

object CheckedDecisions:
  trait Facts:
    def plan(record: ApprovalService.Record): Either[Problems, Option[ArticlePlanCheck]]
    def publish(record: ApprovalService.Record): Either[Problems, Option[ArticlePublishCheck]]

  trait Goals:
    def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]]
    def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]]
    def unfinished: Either[Problems, AutopilotPolicy.Count]

  object Goals:
    def unranked: Goals = new Goals:
      def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]] = Right(None)
      def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]] =
        Right(Map.empty)
      def unfinished: Either[Problems, AutopilotPolicy.Count] = Right(AutopilotPolicy.Count.none)

  trait Owners:
    def of(record: ApprovalService.Record): Either[Problems, Option[Owner]]

  object Owners:
    def none: Owners = new Owners:
      def of(record: ApprovalService.Record): Either[Problems, Option[Owner]] = Right(None)

  trait Records:
    def recorded(outcome: Outcome): Either[Problems, Unit]

  object Records:
    def none: Records = new Records:
      def recorded(outcome: Outcome): Either[Problems, Unit] = Right(())

  final case class Owner(
      manager: Manager.Id,
      item: Option[Manager.Item.Id],
      run: Option[EntityId[RunJobs.Row]],
      mode: Option[AutoDecisions.Mode]
  ) derives CanEqual

  final case class Rules(
      plan: AutoDecisions,
      publish: AutoDecisions,
      goal: AutoDecisions,
      deepest: AutopilotPolicy.Count,
      most: AutopilotPolicy.Count,
      unfinished: AutopilotPolicy.Count,
      openSubGoals: AutopilotPolicy.Count
  ) derives CanEqual

  object Rules:
    def owned(rules: Rules, owner: Option[Owner]): Rules = owner.flatMap(_.mode) match
      case None       => rules
      case Some(mode) =>
        rules
          .modify(_.plan.mode)
          .setTo(mode)
          .modify(_.publish.mode)
          .setTo(mode)
          .modify(_.goal.mode)
          .setTo(mode)

  enum Outcome derives CanEqual:
    case Decided(record: ApprovalService.Record, verdict: Ruling)
    case Waits(record: ApprovalService.Record, verdict: Ruling)
    case Gone(id: Approval.Id)
    case Failed(id: Approval.Id, problems: Problems)

    def event: Option[Manager.Event.Text] = this match
      case Decided(record, verdict) =>
        Lines.decided(record, verdict).map(Manager.Event.Text.lift.carried(_))
      case Waits(record, Ruling.Leave(why)) =>
        Some(
          Manager.Event.Text.lift.carried(
            Lines.of(
              s"approval #${Lines.number(record.id)} (${Lines.text(record.proposed.kind)}) left for a person: " +
                Ruling.Words.held(why)
            )
          )
        )
      case Waits(_, Ruling.Approve(_) | Ruling.Reject(_)) | Gone(_) | Failed(_, _) => None

    def worklog: Option[QueueItem.Text] = this match
      case Decided(record, verdict) =>
        Lines
          .decided(record, verdict)
          .map(line => QueueItem.Text.lift.carried(Lines.cut(Lines.marked(line), 1000)))
      case Waits(_, _) | Gone(_) | Failed(_, _) => None

  def articlePlan: Approval.Kind = Approval.Kind("article-plan")
  def articlePublish: Approval.Kind = Approval.Kind("article-publish")
  def goalPlan: Approval.Kind = Approval.Kind("goal-plan")

  def ordered(
      open: Vector[ApprovalService.Record],
      standings: Map[Approval.Id, GoalFocus.Level]
  ): Vector[ApprovalService.Record] =
    val first: Ordering[(GoalFocus.Level, ApprovalService.At, Approval.Id)] =
      Ordering.Tuple3(using Ordering[GoalFocus.Level].reverse, Ordering[ApprovalService.At], Ordering[Approval.Id])
    open.sortBy(record => (standings.getOrElse(record.id, GoalFocus.Level.none), record.created, record.id))(using
      first
    )

  private[autopilot] def checked(kind: Approval.Kind): Boolean =
    kind == articlePlan || kind == articlePublish || kind == goalPlan

  private[autopilot] def automatic(record: ApprovalService.Record): Boolean =
    (record.state == DecisionState.Approved || record.state == DecisionState.Failed) &&
      record.note.exists(Notes.automatic)

  private object Notes extends Newtype[String, Pure]:
    private[CheckedDecisions] def automatic(note: ApprovalService.Note): Boolean =
      unwrap(lift.carried(note)).startsWith(Ruling.Words.prefix)

  private object Lines extends Newtype[String, Pure]:
    private[CheckedDecisions] def of(line: String): T = carry(line)
    private[CheckedDecisions] def marked(line: T): T = carry(s"${Ruling.Words.prefix} ${unwrap(line)}")
    private[CheckedDecisions] def cut(line: T, most: Int): T = carry(unwrap(line).take(most))
    private[CheckedDecisions] def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String =
      unwrap(lift.carried(value))
    private[CheckedDecisions] def number(id: Approval.Id): Long = Ids.raw(id)
    private[CheckedDecisions] def decided(record: ApprovalService.Record, verdict: Ruling): Option[T] =
      val what = s"${text(record.proposed.kind)} #${number(record.id)} (${text(record.proposed.subject)})"
      val failed =
        if record.state == DecisionState.Failed then
          s" — applying it failed: ${record.result.fold("")(result => text(result))}"
        else ""
      verdict match
        case Ruling.Approve(why) =>
          Some(carry(s"$what approved by the autopilot's checks: ${Ruling.Words.approved(why)}$failed"))
        case Ruling.Reject(why) =>
          Some(carry(s"$what rejected by the autopilot's checks: ${Ruling.Words.rejected(why)}$failed"))
        case Ruling.Leave(_) => None

  private object Ids extends Newtype[Long, Pure]:
    private[CheckedDecisions] def raw(id: Approval.Id): Long = unwrap(lift.carried(id))

  private object Moment extends Newtype[Instant, Pure]:
    private[CheckedDecisions] def dayStart(clock: Clock): T = carry(clock.instant().truncatedTo(ChronoUnit.DAYS))
    private[CheckedDecisions] def before(at: ApprovalService.At, since: T): Boolean =
      unwrap(lift.carried(at)).isBefore(unwrap(since))
