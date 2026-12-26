package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Lease, RunService}
import domain.automation.approvals.{ApprovalRunFacts, ApprovalService, DecisionState}
import domain.automation.autopilot.{
  ArticlePlanCheck,
  ArticlePublishCheck,
  AutoDecisions,
  AutopilotPolicy,
  CheckedDecisions,
  GoalPlanCheck,
  Ruling
}
import domain.automation.focus.GoalFocus
import domain.automation.managers.Manager
import domain.automation.subjects.{AgentRun, Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.database.SharedTransactor
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Clock
import java.util.UUID

import scala.util.Try

abstract class CheckedDecisionsContract extends FunSuite:
  import CheckedDecisionsContract.*

  protected def withApprovals[A](use: CheckedDecisionsContract.World => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def plan(world: World, area: String, shape: Shape): ApprovalService.Record =
    ok(world.approvals.open(proposed(CheckedDecisions.articlePlan, area, shape)))

  private def sweep(
      world: World,
      rules: CheckedDecisions.Rules,
      drain: AutoDecisions.Drainage = AutoDecisions.Drainage.Working,
      permitted: Boolean = true,
      owner: Owner = Owner.Applies,
      standings: Map[String, Int] = Map.empty,
      unfinished: Int = 0,
      openSubGoals: Int = 0,
      managed: Option[AutoDecisions.Mode] = None,
      records: CheckedDecisions.Records = CheckedDecisions.Records.none
  ): Either[Problems, Vector[CheckedDecisions.Outcome]] =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if permitted && principal == Principal.System(SystemRole.Autopilot) then Set(Grant.ResearchWrite.name)
        else Set.empty)
    val decisions = CheckedDecisions(
      world.transaction,
      world.approvals,
      Scripted(world),
      Ranked(standings, planned = unfinished, openSubGoals = openSubGoals),
      Managed(managed),
      effects(world, owner),
      clock
    )
    authorizer
      .lend(Grant.ResearchWrite, Principal.System(SystemRole.Autopilot)) {
        decisions.sweep(rules, drain, records)(using summon[Granted.ResearchWrite], summon[Creator])
      }
      .flatten

  private def state(world: World, id: Approval.Id): DecisionState = ok(world.approvals.found(id)).state

  private def blocking(world: World, kind: Approval.Kind, subject: String, shape: Shape): ApprovalService.Record =
    ok(
      world.approvals.open(
        ApprovalService.Proposed(
          kind,
          Text.subject(subject),
          Some(started(world)),
          Some(Checkpoint.Seq.first),
          Text.payload(shape)
        )
      )
    )

  private def started(world: World): AgentRun.Id =
    val lease = world.storage.leases.claim(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl) match
      case Right(Lease.Standing.Taken(held))   => held
      case Right(Lease.Standing.Renewed(held)) => held
      case other                               => fail(other.toString)
    val record = ok(
      world.storage.runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("compile-article"),
          RunJobs.Target("veii"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes
        )
      )
    )
    ApprovalRunFacts.id(record)

  test("article-publish: a draft of a real run row is checked against that run and published once"):
    withApprovals { world =>
      val draft = blocking(world, CheckedDecisions.articlePublish, "veii", Shape.Free)
      val outcomes = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5)))
      val settled = ok(world.approvals.found(draft.id))
      assertEquals(settled.state, DecisionState.Approved)
      assert(settled.note.exists(note => Text.raw(note).startsWith("autopilot: approved")), settled.note)
      assertEquals(outcomes.map(decided), Vector(true))
      assertEquals(ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5))), Vector.empty)
    }

  test("goal-plan: proposing nothing or sub-goals too deep is rejected, a plan within the depth approved"):
    withApprovals { world =>
      val empty = blocking(world, CheckedDecisions.goalPlan, "empty", Shape.Empty)
      val deep = blocking(world, CheckedDecisions.goalPlan, "deep", Shape.Deep)
      val good = blocking(world, CheckedDecisions.goalPlan, "good", Shape.Free)
      val _ = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5)))
      assertEquals(
        Vector(empty, deep, good).map(record => state(world, record.id)),
        Vector(DecisionState.Rejected, DecisionState.Rejected, DecisionState.Approved)
      )
    }

  test("the sweep takes approvals of pinned and prioritised goals first, then the oldest"):
    withApprovals { world =>
      val older = plan(world, "goal-a", Shape.Free)
      val pinned = plan(world, "goal-b", Shape.Free)
      val once = ok(
        sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5, most = 1), standings = Map("goal-b" -> 1000))
      )
      assertEquals(once.size, 1)
      assertEquals((state(world, pinned.id), state(world, older.id)), (DecisionState.Approved, DecisionState.Open))
      val ordered = CheckedDecisions.ordered(
        Vector(older, pinned),
        Map(pinned.id -> GoalFocus.Level.standing(GoalFocus.Level.none, GoalFocus.Pin.Pinned))
      )
      assertEquals(ordered.map(_.id), Vector(pinned.id, older.id))
      assertEquals(CheckedDecisions.ordered(Vector(pinned, older), Map.empty).map(_.id), Vector(older.id, pinned.id))
    }

  test("manual mode decides nothing and writes nothing"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val outcomes = ok(sweep(world, rules(AutoDecisions.Mode.Manual, perDay = 5)))
      assertEquals(outcomes.map(waiting), Vector(Some(Ruling.Held.Gate(AutoDecisions.Reason.Manual))))
      assertEquals(ok(world.approvals.snapshot), Vector(ok(world.approvals.found(open.id))))
      assertEquals(state(world, open.id), DecisionState.Open)
    }

  test("a checked plan is approved once, with the owner's effect in the same decision"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val first = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5)))
      val settled = ok(world.approvals.found(open.id))
      assertEquals(settled.state, DecisionState.Approved)
      assertEquals(settled.result, Some(ApprovalService.Result("the owner applied it")))
      assert(settled.note.exists(note => Text.raw(note).startsWith("autopilot: approved")), settled.note)
      assert(first.headOption.exists(decided), first)
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.kind == ownerKind), 1)
      assertEquals(ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5))), Vector.empty)
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.kind == ownerKind), 1)
    }

  test("a plan whose check fails is rejected with the reason, and its effect never runs"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Taken)
      val _ = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5)))
      val settled = ok(world.approvals.found(open.id))
      assertEquals(settled.state, DecisionState.Rejected)
      assert(settled.note.exists(note => Text.raw(note).contains("the slug is taken now")), settled.note)
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.kind == ownerKind), 0)
    }

  test("a failing effect stays a failure: the decision is recorded failed, its writes undone, and never retried"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val _ = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), owner = Owner.Refuses))
      val settled = ok(world.approvals.found(open.id))
      assertEquals(settled.state, DecisionState.Failed)
      assertEquals(settled.result, Some(ApprovalService.Result("owner refused")))
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.kind == ownerKind), 0)
      assertEquals(ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5))), Vector.empty)
      assertEquals(state(world, open.id), DecisionState.Failed)
    }

  test("without the autopilot's authority the sweep is refused and writes nothing"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val before = ok(world.approvals.snapshot)
      assert(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), permitted = false).isLeft)
      assertEquals(ok(world.approvals.snapshot), before)
      assertEquals(state(world, open.id), DecisionState.Open)
    }

  test("a drain decides nothing"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val outcomes =
        ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), drain = AutoDecisions.Drainage.Draining))
      assertEquals(outcomes.map(waiting), Vector(Some(Ruling.Held.Gate(AutoDecisions.Reason.Draining))))
      assertEquals(state(world, open.id), DecisionState.Open)
    }

  test("the day's cap is counted per area from the autopilot's own decisions"):
    withApprovals { world =>
      val first = plan(world, "goal-a", Shape.Free)
      val second = plan(world, "goal-a", Shape.Free)
      val elsewhere = plan(world, "goal-b", Shape.Free)
      val outcomes = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 1)))
      assertEquals(state(world, first.id), DecisionState.Approved)
      assertEquals(state(world, second.id), DecisionState.Open)
      assertEquals(state(world, elsewhere.id), DecisionState.Approved)
      assert(outcomes.exists(outcome => waiting(outcome).exists(isCapReached)), outcomes)
    }

  test("older approvals a person decides never crowd the checked ones out of a tick's window"):
    withApprovals { world =>
      val _ = ok(
        world.approvals.open(
          ApprovalService.Proposed(ownerKind, Subject("zzolder"), None, None, ApprovalService.Payload("{}"))
        )
      )
      val open = plan(world, "goal-a", Shape.Free)
      val _ = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5, most = 1)))
      assertEquals(state(world, open.id), DecisionState.Approved)
    }

  test("an approval a person decided meanwhile is left as the person decided it"):
    withApprovals { world =>
      val open = plan(world, "goal-a", Shape.Free)
      val _ = ok(
        world.approvals.decide(open.id, ApprovalService.Decision.Reject, None)(effects(world, Owner.Applies))(using
          Granted.ResearchWrite(Principal.Local),
          summon[Creator]
        )
      )
      assertEquals(ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5))), Vector.empty)
      assertEquals(state(world, open.id), DecisionState.Rejected)
    }

  test("goal plans wait untouched while more planned goals than max-unfinished-goals are unfinished"):
    withApprovals { world =>
      val good = blocking(world, CheckedDecisions.goalPlan, "good", Shape.Free)
      val area = plan(world, "goal-a", Shape.Free)
      val limited = rules(AutoDecisions.Mode.Automatic, perDay = 5, unfinished = 2)
      val outcomes = ok(sweep(world, limited, unfinished = 3))
      assertEquals(outcomes.map(decided), Vector(true))
      assertEquals((state(world, good.id), state(world, area.id)), (DecisionState.Open, DecisionState.Approved))
      val _ = ok(sweep(world, limited, unfinished = 2))
      assertEquals(state(world, good.id), DecisionState.Approved)
    }

  test("a goal plan whose sub-goals would pass max-open-sub-goals is left for a person"):
    withApprovals { world =>
      val crowded = blocking(world, CheckedDecisions.goalPlan, "crowded", Shape.Free)
      val outcomes =
        ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5, openSubGoals = 3), openSubGoals = 3))
      assertEquals(
        outcomes.map(waiting),
        Vector(Some(Ruling.Held.OpenSubGoals(open = Raw.count(3), proposed = Raw.count(1), most = Raw.count(3))))
      )
      assertEquals(state(world, crowded.id), DecisionState.Open)
      assert(outcomes.flatMap(_.event).exists(text => Text.raw(text).contains("left for a person")), outcomes)
      assertEquals(outcomes.flatMap(_.worklog), Vector.empty)
    }

  test("the manager's autoApprove wins over the kind's mode, both ways"):
    withApprovals { world =>
      val held = plan(world, "goal-a", Shape.Free)
      val _ =
        ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), managed = Some(AutoDecisions.Mode.Manual)))
      assertEquals(state(world, held.id), DecisionState.Open)
      val outcomes =
        ok(sweep(world, rules(AutoDecisions.Mode.Manual, perDay = 5), managed = Some(AutoDecisions.Mode.Automatic)))
      assertEquals(state(world, held.id), DecisionState.Approved)
      assert(
        outcomes.flatMap(_.worklog).exists(line => Text.raw(line).startsWith("autopilot: article-plan #")),
        outcomes
      )
      assert(outcomes.flatMap(_.event).exists(text => Text.raw(text).contains("approved by the autopilot's checks")))
    }

  test("the decision's records are written in its transaction: both land, or neither"):
    withApprovals { world =>
      val kept = plan(world, "goal-a", Shape.Free)
      val _ = ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), records = Noting(world, fails = false)))
      assertEquals(state(world, kept.id), DecisionState.Approved)
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.subject == Text.subject("noted")), 1)
    }
    withApprovals { world =>
      val undone = plan(world, "goal-b", Shape.Free)
      val outcomes =
        ok(sweep(world, rules(AutoDecisions.Mode.Automatic, perDay = 5), records = Noting(world, fails = true)))
      assertEquals(outcomes, Vector(CheckedDecisions.Outcome.Failed(undone.id, NonEmptyVector.one(Unrecorded.Lost))))
      assertEquals(state(world, undone.id), DecisionState.Open)
      assertEquals(ok(world.approvals.snapshot).count(_.proposed.subject == Text.subject("noted")), 0)
    }

object CheckedDecisionsContract:
  enum Unrecorded extends Problem derives CanEqual:
    case Lost
    def outcome: Outcome = Outcome.Fault

  final class Noting(world: World, fails: Boolean) extends CheckedDecisions.Records:
    def recorded(outcome: CheckedDecisions.Outcome): Either[Problems, Unit] =
      given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))
      world.approvals
        .open(proposed(ownerKind, "noted", Shape.Free))
        .flatMap(_ => if fails then Left(NonEmptyVector.one(Unrecorded.Lost)) else Right(()))

  final case class World(approvals: ApprovalService, transaction: SharedTransactor, storage: RunStorage)

  def clock: Clock = TestComposition.clock

  def ownerKind: Approval.Kind = Approval.Kind("article-filter")

  enum Shape derives CanEqual:
    case Free, Taken, Empty, Deep

  enum Owner derives CanEqual:
    case Applies, Refuses

  def rules(
      mode: AutoDecisions.Mode,
      perDay: Int,
      most: Int = 10,
      unfinished: Int = 0,
      openSubGoals: Int = 5
  ): CheckedDecisions.Rules =
    val decisions = AutoDecisions(
      mode,
      perDay = Raw.decisions(perDay),
      share = AutoDecisions.Share.lift.carried(Raw.number(0)),
      ceiling = Raw.decisions(perDay)
    )
    CheckedDecisions.Rules(
      plan = decisions,
      publish = decisions,
      goal = decisions,
      deepest = Raw.count(2),
      most = Raw.count(most),
      unfinished = Raw.count(unfinished),
      openSubGoals = Raw.count(openSubGoals)
    )

  def proposed(kind: Approval.Kind, area: String, shape: Shape): ApprovalService.Proposed =
    ApprovalService.Proposed(kind, Text.subject(area), None, None, Text.payload(shape))

  def waiting(outcome: CheckedDecisions.Outcome): Option[Ruling.Held] = outcome match
    case CheckedDecisions.Outcome.Waits(_, Ruling.Leave(why)) => Some(why)
    case CheckedDecisions.Outcome.Waits(_, _) | CheckedDecisions.Outcome.Decided(_, _) |
        CheckedDecisions.Outcome.Gone(_) | CheckedDecisions.Outcome.Failed(_, _) =>
      None

  def decided(outcome: CheckedDecisions.Outcome): Boolean = outcome match
    case CheckedDecisions.Outcome.Decided(_, _) => true
    case CheckedDecisions.Outcome.Waits(_, _) | CheckedDecisions.Outcome.Gone(_) |
        CheckedDecisions.Outcome.Failed(_, _) =>
      false

  def isCapReached(held: Ruling.Held): Boolean = held match
    case Ruling.Held.CapReached(_, _) => true
    case Ruling.Held.OverCap(_, _) | Ruling.Held.Gate(_) | Ruling.Held.Unreadable | Ruling.Held.OpenSubGoals(_, _, _) =>
      false

  def effects(world: World, owner: Owner): ApprovalService.Effects = new ApprovalService.Effects:
    def validate(record: ApprovalService.Record): Either[Problems, Unit] = Right(())
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
      world.approvals
        .open(ApprovalService.Proposed(ownerKind, record.proposed.subject, None, None, ApprovalService.Payload("{}")))
        .flatMap(_ =>
          owner match
            case Owner.Applies => Right(ApprovalService.Result("the owner applied it"))
            case Owner.Refuses => Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
        )
    def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("owner refused")

  final class Managed(mode: Option[AutoDecisions.Mode]) extends CheckedDecisions.Owners:
    def of(record: ApprovalService.Record): Either[Problems, Option[CheckedDecisions.Owner]] =
      Right(mode.map(found => CheckedDecisions.Owner(Manager.Id("seed:goal-a"), None, None, Some(found))))

  final class Ranked(standings: Map[String, Int], planned: Int, openSubGoals: Int) extends CheckedDecisions.Goals:
    def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]] =
      Right(
        Text
          .shape(record.proposed.payload)
          .map(shape =>
            GoalPlanCheck(
              subGoals = Raw.count(if shape == Shape.Empty then 0 else 1),
              queries = Raw.count(if shape == Shape.Free then 1 else 0),
              works = Raw.count(0),
              depth = Raw.count(if shape == Shape.Deep then 2 else 0),
              openSubGoals = Raw.count(openSubGoals)
            )
          )
      )
    def unfinished: Either[Problems, AutopilotPolicy.Count] = Right(Raw.count(planned))
    def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]] =
      Right(
        records
          .flatMap(record =>
            standings.get(Text.raw(record.proposed.subject)).map(level => record.id -> Raw.level(level))
          )
          .toMap
      )

  final class Scripted(world: World) extends CheckedDecisions.Facts:
    def publish(record: ApprovalService.Record): Either[Problems, Option[ArticlePublishCheck]] =
      Text.row(record.proposed.run) match
        case None     => Right(None)
        case Some(id) =>
          world.storage.runs.found(id) match
            case Left(problems) if problems.toVector.exists(_.outcome == Outcome.NotFound) => Right(None)
            case Left(problems)                                                            => Left(problems)
            case Right(_)                                                                  =>
              Right(
                Some(
                  ArticlePublishCheck(
                    Ruling.Slug("veii"),
                    ArticlePublishCheck.Change.Update,
                    ArticlePublishCheck.Filter.Recorded,
                    Some(Raw.count(5)),
                    Vector.empty,
                    cited = Raw.count(3),
                    slug = ArticlePlanCheck.Availability.Taken,
                    least = Raw.count(3)
                  )
                )
              )
    def plan(record: ApprovalService.Record): Either[Problems, Option[ArticlePlanCheck]] =
      Right(
        Text
          .shape(record.proposed.payload)
          .map(shape =>
            ArticlePlanCheck(
              Vector(
                ArticlePlanCheck.Article(
                  Ruling.Slug("planned-article"),
                  if shape == Shape.Taken then ArticlePlanCheck.Availability.Taken
                  else ArticlePlanCheck.Availability.Free,
                  Raw.count(4)
                )
              ),
              Raw.count(2)
            )
          )
      )

  object Raw extends Newtype[Int, Pure]:
    def number(value: Int): T = carry(value)
    def count(value: Int): AutopilotPolicy.Count = AutopilotPolicy.Count.lift.carried(carry(value))
    def decisions(value: Int): AutoDecisions.Count = AutoDecisions.Count.lift.carried(carry(value))
    def level(value: Int): GoalFocus.Level = GoalFocus.Level.lift.carried(carry(value))

  object Text extends Newtype[String, Pure]:
    def subject(area: String): Subject = Subject.lift.carried(carry(area))
    def payload(shape: Shape): ApprovalService.Payload =
      ApprovalService.Payload.lift.carried(carry(shape match
        case Shape.Free  => """{"shape": "free"}"""
        case Shape.Taken => """{"shape": "taken"}"""
        case Shape.Empty => """{"shape": "empty"}"""
        case Shape.Deep  => """{"shape": "deep"}"""))
    def shape(payload: ApprovalService.Payload): Option[Shape] =
      Some(unwrap(lift.carried(payload))).collect {
        case written if written.contains("\"taken\"") => Shape.Taken
        case written if written.contains("\"free\"")  => Shape.Free
        case written if written.contains("\"empty\"") => Shape.Empty
        case written if written.contains("\"deep\"")  => Shape.Deep
      }
    def row(run: Option[AgentRun.Id]): Option[Id[RunJobs.Row]] =
      run.flatMap(id => Try(UUID.fromString(unwrap(lift.carried(id)))).toOption).map(Id.of[RunJobs.Row])
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))
