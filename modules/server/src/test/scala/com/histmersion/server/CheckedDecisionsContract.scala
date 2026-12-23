package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.autopilot.{
  ArticlePlanCheck,
  ArticlePublishCheck,
  AutoDecisions,
  AutopilotPolicy,
  CheckedDecisions,
  Ruling
}
import domain.automation.subjects.{Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Clock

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
      owner: Owner = Owner.Applies
  ): Either[Problems, Vector[CheckedDecisions.Outcome]] =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if permitted && principal == Principal.System(SystemRole.Autopilot) then Set(Grant.ResearchWrite.name)
        else Set.empty)
    val decisions = CheckedDecisions(world.transaction, world.approvals, Scripted, effects(world, owner), clock)
    authorizer
      .lend(Grant.ResearchWrite, Principal.System(SystemRole.Autopilot)) {
        decisions.sweep(rules, drain)(using summon[Granted.ResearchWrite], summon[Creator])
      }
      .flatten

  private def state(world: World, id: Approval.Id): DecisionState = ok(world.approvals.found(id)).state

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

object CheckedDecisionsContract:
  final case class World(approvals: ApprovalService, transaction: SharedTransactor)

  def clock: Clock = TestComposition.clock

  def ownerKind: Approval.Kind = Approval.Kind("article-filter")

  enum Shape derives CanEqual:
    case Free, Taken

  enum Owner derives CanEqual:
    case Applies, Refuses

  def rules(mode: AutoDecisions.Mode, perDay: Int, most: Int = 10): CheckedDecisions.Rules =
    val decisions = AutoDecisions(
      mode,
      perDay = Raw.decisions(perDay),
      share = AutoDecisions.Share.lift.carried(Raw.number(0)),
      ceiling = Raw.decisions(perDay)
    )
    CheckedDecisions.Rules(plan = decisions, publish = decisions, most = Raw.count(most))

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
    case Ruling.Held.CapReached(_, _)                                             => true
    case Ruling.Held.OverCap(_, _) | Ruling.Held.Gate(_) | Ruling.Held.Unreadable => false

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

  object Scripted extends CheckedDecisions.Facts:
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
    def publish(record: ApprovalService.Record): Either[Problems, Option[ArticlePublishCheck]] = Right(None)

  object Raw extends Newtype[Int, Pure]:
    def number(value: Int): T = carry(value)
    def count(value: Int): AutopilotPolicy.Count = AutopilotPolicy.Count.lift.carried(carry(value))
    def decisions(value: Int): AutoDecisions.Count = AutoDecisions.Count.lift.carried(carry(value))

  object Text extends Newtype[String, Pure]:
    def subject(area: String): Subject = Subject.lift.carried(carry(area))
    def payload(shape: Shape): ApprovalService.Payload =
      ApprovalService.Payload.lift.carried(carry(shape match
        case Shape.Free  => """{"shape": "free"}"""
        case Shape.Taken => """{"shape": "taken"}"""))
    def shape(payload: ApprovalService.Payload): Option[Shape] =
      Some(unwrap(lift.carried(payload))).collect {
        case written if written.contains("\"taken\"") => Shape.Taken
        case written if written.contains("\"free\"")  => Shape.Free
      }
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))
