package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import domain.automation.agents.{AgentStateService, Checkpoint, Scratch}
import domain.automation.approvals.{
  ApprovalControllers,
  ApprovalService,
  DecisionPolicy,
  DecisionState,
  StoredProposals
}
import domain.automation.subjects.{AgentRun, Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.registry.Caller
import util.database.{DatabaseProblem, SharedTransactor}
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicInteger

abstract class ApprovalServiceContract extends FunSuite:
  import ApprovalServiceContract.*

  protected def withWorld[A](use: World => A): A

  private given Creator = creator
  private inline given granted: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)

  private def opened(world: World, proposed: ApprovalService.Proposed = proposal): ApprovalService.Record =
    world.approvals.open(proposed).fold(problems => fail(problems.toString), identity)

  private def decided(world: World, id: Approval.Id, effects: ApprovalService.Effects): ApprovalService.Record =
    world.approvals
      .decide(id, ApprovalService.Decision.Approve, None)(effects)
      .fold(problems => fail(problems.toString), identity)

  test("Q7: approving commits the owner's effect and the final decision together, exactly once"):
    withWorld { world =>
      val row = opened(world)
      val calls = AtomicInteger()
      val effects = effect(world, calls)
      val done = decided(world, row.id, effects)
      assertEquals(done.state, DecisionState.Approved)
      assertEquals(done.decided, Some(ApprovalService.At.lift.carried(At.of(clock.instant()))))
      assertEquals(world.scratch.found(key).map(_.value), Right(Scratch.Value("1")))
      assertEquals(
        world.approvals.decide(row.id, ApprovalService.Decision.Reject, None)(effects),
        Left(NonEmptyVector.one(ApprovalService.Refused.Decided(row.id)))
      )
      assertEquals(world.approvals.found(row.id), Right(done))
      assertEquals(calls.get(), 1)
    }

  test("automatic proposals publish the owner effect and final approved record together"):
    withWorld { world =>
      val calls = AtomicInteger()
      val policy = DecisionPolicy(automatic = Set(proposal.kind), Set.empty, authority = Set(proposal.kind), None)
      val answer = world.approvals.propose(proposal, policy)(effect(world, calls))
      assertEquals(answer.map(_.state), Right(DecisionState.Approved))
      assertEquals(answer.map(_.result), Right(Some(ApprovalService.Result("applied automatically: applied"))))
      assertEquals(world.scratch.found(key).map(_.value), Right(Scratch.Value("1")))
      assertEquals(calls.get(), 1)
    }

  test("automatic effect refusal retains failed, rolls back the owner and stays in the automatic facet"):
    withWorld { world =>
      val policy = DecisionPolicy(automatic = Set(proposal.kind), Set.empty, authority = Set(proposal.kind), None)
      val answer = world.approvals.propose(proposal, policy)(effect(world, AtomicInteger(), failAfterWrite = true))
      assertEquals(answer.map(_.state), Right(DecisionState.Failed))
      assert(world.scratch.found(key).isLeft)
      assertEquals(
        controllers(world).list(query(state = Some(Wire.Word("all")))).map(_.approvals.flatMap(_.decidedBy)),
        Right(Vector(Wire.Word("auto")))
      )
    }

  test("manual, held and missing-authority proposals never invoke automatic effects"):
    Vector(
      DecisionPolicy(Set.empty, Set.empty, authority = Set(proposal.kind), None),
      DecisionPolicy(automatic = Set(proposal.kind), held = Set(proposal.kind), authority = Set(proposal.kind), None),
      DecisionPolicy(automatic = Set(proposal.kind), Set.empty, Set.empty, None)
    ).foreach { policy =>
      withWorld { world =>
        val calls = AtomicInteger()
        assertEquals(
          world.approvals.propose(proposal, policy)(effect(world, calls)).map(_.state),
          Right(DecisionState.Open)
        )
        assertEquals(calls.get(), 0)
        assert(world.scratch.found(key).isLeft)
      }
    }

  test("run-specific reads keep oldest-first time and id order and exclude runless proposals"):
    withWorld { world =>
      val first = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("goal-plan"),
          Subject("goal"),
          Some(run),
          Some(Checkpoint.Seq(2)),
          ApprovalService.Payload("{}")
        )
      )
      val second = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("goal-plan"),
          Subject("goal"),
          Some(run),
          Some(Checkpoint.Seq(1)),
          ApprovalService.Payload("{}")
        )
      )
      val _ = opened(world)
      assertEquals(world.approvals.forRun(run), Right(Vector(first, second)))
      assertEquals(world.approvals.forRun(AgentRun.Id("absent")), Right(Vector.empty))
    }

  test("outer rollback removes an automatic proposal and its owner effect together"):
    withWorld { world =>
      val policy = DecisionPolicy(automatic = Set(proposal.kind), Set.empty, authority = Set(proposal.kind), None)
      val answer = world.shared.atomically {
        val _ = world.approvals
          .propose(proposal, policy)(effect(world, AtomicInteger()))
          .fold(problems => fail(problems.toString), identity)
        Left(refused)
      }
      assertEquals(answer, Left(refused))
      assertEquals(world.approvals.snapshot, Right(Vector.empty))
      assert(world.scratch.found(key).isLeft)
    }

  test("Q7: an effect that fails after an owner write rolls it back and commits failed, never approved"):
    withWorld { world =>
      val row = opened(world)
      val calls = AtomicInteger()
      val done = decided(world, row.id, effect(world, calls, failAfterWrite = true))
      assertEquals(done.state, DecisionState.Failed)
      assertEquals(done.result, Some(ApprovalService.Result("owner refused")))
      assert(world.scratch.found(key).isLeft)
      assertEquals(world.approvals.found(row.id), Right(done))
      assertEquals(
        world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(effect(world, calls)),
        Left(NonEmptyVector.one(ApprovalService.Refused.Decided(row.id)))
      )
      assertEquals(calls.get(), 1)
    }

  test("the tally counts the open approvals and the latest proposal or decision, as the snapshot has them"):
    withWorld { world =>
      def tally: ApprovalService.Tally = world.approvals.tally.fold(problems => fail(problems.toString), identity)
      assertEquals(tally, ApprovalService.Tally.of(Vector.empty))
      val row = opened(world)
      assertEquals(tally.open, ApprovalService.Tally.Open(1))
      val done = world.approvals
        .decide(row.id, ApprovalService.Decision.Reject, None)(effect(world, AtomicInteger()))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(tally.open, ApprovalService.Tally.Open(0))
      assertEquals(tally, ApprovalService.Tally.of(world.approvals.snapshot.getOrElse(fail("snapshot"))))
      assertEquals(tally.latest, done.decided)
    }

  test("pending holds the open approvals and those decided since the moment, in the snapshot's order"):
    withWorld { world =>
      def pending(since: Instant): Vector[ApprovalService.Record] =
        world.approvals
          .pending(ApprovalService.At.lift.carried(At.of(since)))
          .fold(problems => fail(problems.toString), identity)
      val rows = Vector.fill(3)(opened(world))
      val rejected = rows.headOption.getOrElse(fail("nothing opened"))
      val _ = world.approvals
        .decide(rejected.id, ApprovalService.Decision.Reject, None)(effect(world, AtomicInteger()))
        .fold(problems => fail(problems.toString), identity)
      val snapshot = world.approvals.snapshot.fold(problems => fail(problems.toString), identity)
      assertEquals(pending(clock.instant()), snapshot)
      val later = clock.instant().plusSeconds(1)
      assertEquals(pending(later), snapshot.filter(_.state == DecisionState.Open))
      assertEquals(pending(later).map(_.id).toSet, rows.drop(1).map(_.id).toSet)
    }

  test("the outlines are the snapshot without proposals, and chosen reads the asked rows in the snapshot's order"):
    withWorld { world =>
      val rows = Vector.fill(4)(opened(world))
      val rejected = rows.headOption.getOrElse(fail("nothing opened"))
      val _ = world.approvals
        .decide(rejected.id, ApprovalService.Decision.Reject, None)(effect(world, AtomicInteger()))
        .fold(problems => fail(problems.toString), identity)
      val snapshot = world.approvals.snapshot.fold(problems => fail(problems.toString), identity)
      assertEquals(world.approvals.outlines, Right(snapshot.map(_.outline)))
      val asked = Set(rejected.id) ++ rows.lastOption.map(_.id)
      assertEquals(world.approvals.chosen(asked), Right(snapshot.filter(row => asked(row.id))))
      assertEquals(world.approvals.chosen(Set.empty), Right(Vector.empty))
      assertEquals(world.approvals.chosen(Set(Approval.Id(Long.MaxValue))), Right(Vector.empty))
    }

  test("rejecting publishes no owner effect, and a note is trimmed"):
    withWorld { world =>
      val row = opened(world)
      val calls = AtomicInteger()
      val answer =
        world.approvals.decide(row.id, ApprovalService.Decision.Reject, Some(ApprovalService.Note("  no  ")))(
          effect(world, calls)
        )
      assertEquals(answer.map(_.state), Right(DecisionState.Rejected))
      assertEquals(answer.map(_.note), Right(Some(ApprovalService.Note("no"))))
      assertEquals(calls.get(), 0)
      assert(world.scratch.found(key).isLeft)
    }

  test("a crash after the owner write leaves the approval open and the owner unchanged; recovery can decide it"):
    withWorld { world =>
      val row = opened(world)
      val calls = AtomicInteger()
      val _ = intercept[IllegalArgumentException] {
        world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(effect(world, calls, crash = true))
      }
      assertEquals(world.approvals.found(row.id), Right(row))
      assert(world.scratch.found(key).isLeft)
      assertEquals(decided(world, row.id, effect(world, calls)).state, DecisionState.Approved)
      assertEquals(calls.get(), 2)
    }

  test("an outer transaction refusal rolls back the final decision and the owner's effect"):
    withWorld { world =>
      val row = opened(world)
      assertEquals(
        world.shared.atomically {
          val _ = decided(world, row.id, effect(world, AtomicInteger()))
          Left(refused)
        },
        Left(refused)
      )
      assertEquals(world.approvals.found(row.id), Right(row))
      assert(world.scratch.found(key).isLeft)
    }

  test("law: concurrent claims let exactly one decider settle and run the effect"):
    withWorld { world =>
      val row = opened(world)
      val calls = AtomicInteger()
      val effects = effect(world, calls)
      val answers = Scope.supervised {
        Vector
          .fill(8)(
            Scope.fork(
              world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(effects)(using
                Granted.ResearchWrite(Principal.Local),
                ApprovalServiceContract.creator
              )
            )
          )
          .map(_.join())
      }
      assertEquals(answers.count(_.isRight), 1)
      assertEquals(answers.count(_.isLeft), 7)
      answers.foreach {
        case Left(problems) => assertEquals(problems, NonEmptyVector.one(ApprovalService.Refused.Decided(row.id)))
        case Right(done)    => assertEquals(done.state, DecisionState.Approved)
      }
      assertEquals(calls.get(), 1)
    }

  test("a blocking proposal opens once per run and step, retaining its immutable payload and creator"):
    withWorld { world =>
      val proposed = ApprovalService.Proposed(
        Approval.Kind("goal-plan"),
        Subject("goal"),
        Some(run),
        Some(Checkpoint.Seq(1)),
        ApprovalService.Payload("{}")
      )
      val first = opened(world, proposed)
      val other = ApprovalService.Proposed(
        Approval.Kind("goal-plan"),
        Subject("changed"),
        Some(run),
        Some(Checkpoint.Seq(1)),
        ApprovalService.Payload("[]")
      )
      assertEquals(world.approvals.open(other), Right(first))
      assertEquals(first.creator, creator)
      assertEquals(world.approvals.snapshot.map(_.size), Right(1))
    }

  test("decide before wait: the blocking decision is durable and performs no continuation here"):
    withWorld { world =>
      val row = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("goal-plan"),
          Subject("goal"),
          Some(run),
          Some(Checkpoint.Seq(1)),
          ApprovalService.Payload("{}")
        )
      )
      val calls = AtomicInteger()
      assertEquals(decided(world, row.id, effect(world, calls)).state, DecisionState.Approved)
      assertEquals(calls.get(), 0)
      assertEquals(world.approvals.found(row.id).map(_.state), Right(DecisionState.Approved))
    }

  test("cancelling closes only open blocking steps, retaining decided steps and nonblocking proposals"):
    withWorld { world =>
      val waiting = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("goal-plan"),
          Subject("goal"),
          Some(run),
          Some(Checkpoint.Seq(1)),
          ApprovalService.Payload("{}")
        )
      )
      val second = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("goal-plan"),
          Subject("goal"),
          Some(run),
          Some(Checkpoint.Seq(2)),
          ApprovalService.Payload("{}")
        )
      )
      val other = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("article-plan"),
          Subject("goal"),
          Some(run),
          None,
          ApprovalService.Payload("{}")
        )
      )
      assertEquals(
        world.approvals.closeForRun(run, ApprovalService.Result("cancelled")).map(_.map(_.id)),
        Right(Vector(waiting.id, second.id))
      )
      assertEquals(world.approvals.found(waiting.id).map(_.state), Right(DecisionState.Rejected))
      assertEquals(world.approvals.found(other.id).map(_.state), Right(DecisionState.Open))
      assertEquals(world.approvals.closeForRun(run, ApprovalService.Result("again")), Right(Vector.empty))
    }

  test("law: equal clocks order by descending id, and every stored proposal survives a reread"):
    withWorld { world =>
      val rows = Vector.fill(20)(opened(world))
      assertEquals(world.approvals.snapshot, Right(rows.reverse))
      rows.foreach(row => assertEquals(world.approvals.found(row.id), Right(row)))
    }

  test("missing and invalid blocking approvals publish nothing"):
    withWorld { world =>
      assertEquals(
        world.approvals.found(Approval.Id(999)),
        Left(NonEmptyVector.one(ApprovalService.Refused.Missing(Approval.Id(999))))
      )
      assertEquals(
        world.approvals.open(
          ApprovalService
            .Proposed(Approval.Kind("goal-plan"), Subject("goal"), None, None, ApprovalService.Payload("{}"))
        ),
        Left(NonEmptyVector.one(ApprovalService.Refused.MissingRun))
      )
      assertEquals(world.approvals.snapshot, Right(Vector.empty))
    }

  private def controllers(world: World, approvals: Option[ApprovalService] = None): ApprovalControllers =
    ApprovalControllers(
      approvals.getOrElse(world.approvals),
      StoredProposals(),
      new ApprovalService.Runs:
        def facts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, ApprovalService.RunContext]] =
          Right(
            runs
              .map(id =>
                id -> ApprovalService.RunContext(goal = Some(Subject("goal")), manager = Some(Subject("manager")))
              )
              .toMap
          )
      ,
      Vector.empty,
      Live.fixed(DecisionPolicy(automatic = Set.empty, held = Set.empty, authority = Set.empty, autoWait = None)),
      Live.fixed(
        ApprovalService
          .Limits(page = ApprovalService.Size(2), most = ApprovalService.Size(50), note = ApprovalService.Size(2000))
      ),
      AgentsAnswers(),
      ApprovalControllers.Outlook.none,
      clock
    )

  private def query(
      state: Option[Wire.Word] = None,
      kind: Option[Wire.Word] = None,
      goal: Option[Wire.Word] = None,
      before: Option[Wire.Id] = None,
      upTo: Option[Wire.Id] = None
  ): Wire.Query =
    Wire.Query(
      state = state,
      kind = kind,
      subject = None,
      goal = goal,
      decidedBy = None,
      limit = None,
      before = before,
      upTo = upTo
    )

  test("cursor pages retain tied-clock order; facets ignore only their own filter"):
    withWorld { world =>
      val first = opened(world)
      val middle = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("article-plan"),
          Subject("goal"),
          None,
          None,
          ApprovalService.Payload("{}")
        )
      )
      val last = opened(world)
      val controller = controllers(world)
      val page = controller.list(query()).fold(problems => fail(problems.toString), identity)
      assertEquals(page.approvals.map(_.id), Vector(last.id, middle.id).map(Wire.Id.lift.carried(_)))
      assertEquals(page.next, Some(Wire.Id.lift.carried(middle.id)))
      assertEquals(
        controller.list(query(before = page.next)).map(_.approvals.map(_.id)),
        Right(Vector(Wire.Id.lift.carried(first.id)))
      )
      val filtered = controller
        .list(query(kind = Some(Wire.Word("article-filter"))))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(filtered.kinds.map(_.value).toSet, Set(Wire.Word("article-filter"), Wire.Word("article-plan")))
      val _ = world.approvals
        .decide(first.id, ApprovalService.Decision.Reject, None)(effect(world, AtomicInteger()))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        controller.list(query()).map(_.states),
        Right(Vector(Wire.Facet(Wire.Word("open"), Wire.Count(2)), Wire.Facet(Wire.Word("rejected"), Wire.Count(1))))
      )
      assert(controller.list(query(before = Some(Wire.Id(999)))).isLeft)
    }

  test("the run-facts interface supplies goal and manager matches without a second run store"):
    withWorld { world =>
      val row = opened(
        world,
        ApprovalService.Proposed(
          Approval.Kind("article-plan"),
          Subject("article"),
          Some(run),
          None,
          ApprovalService.Payload("{}")
        )
      )
      assertEquals(
        controllers(world).list(query(goal = Some(Wire.Word("goal")))).map(_.approvals.map(_.id)),
        Right(Vector(Wire.Id.lift.carried(row.id)))
      )
    }

  test("digest facets put supplementary Unicode after BMP text in the database's byte order"):
    withWorld { world =>
      Vector(Subject("𐀀"), Subject("\uE000"), Subject("a")).foreach(subject =>
        opened(
          world,
          ApprovalService.Proposed(Approval.Kind("article-plan"), subject, None, None, ApprovalService.Payload("{}"))
        )
      )
      assertEquals(
        controllers(world).digest.map(_.kinds.flatMap(_.subjects.map(_.value))),
        Right(Vector(Wire.Word("a"), Wire.Word("\uE000"), Wire.Word("𐀀")))
      )
    }

  test("the digest reads only the open approvals, never the whole approval history"):
    withWorld { world =>
      val oldest = opened(world)
      val _ = opened(world)
      val _ = opened(world)
      val _ = world.approvals
        .decide(oldest.id, ApprovalService.Decision.Reject, None)(effect(world, AtomicInteger()))
        .fold(problems => fail(problems.toString), identity)
      val refusing = controllers(world, Some(HistoryRefused(world.approvals))).digest
      assertEquals(refusing, controllers(world).digest)
      assertEquals(refusing.map(_.total), Right(Wire.Count(2)))
    }

  test("bulk preview writes nothing; a bounded bulk rejection uses the same final decision"):
    withWorld { world =>
      val first = opened(world)
      val last = opened(world)
      val controller = controllers(world)
      def asked(preview: Wire.Flag): Wire.Bulk = Wire.Bulk(
        decision = Wire.Word("reject"),
        kind = Some(Wire.Word("article-filter")),
        subject = None,
        ids = None,
        note = None,
        dryRun = Some(preview),
        limit = Some(Wire.Count(1))
      )
      val blank = Wire.Bulk(
        decision = Wire.Word("reject"),
        kind = Some(Wire.Word(" ")),
        subject = None,
        ids = None,
        note = None,
        dryRun = None,
        limit = None
      )
      assert(controller.decideAll(blank, Caller.direct(Principal.Local)).isLeft)
      assertEquals(
        controller.decideAll(asked(Wire.Flag(literal = true)), Caller.direct(Principal.Local)).map(_.decided),
        Right(Vector(Wire.Id.lift.carried(first.id)))
      )
      assertEquals(world.approvals.snapshot.map(_.map(_.state)), Right(Vector(DecisionState.Open, DecisionState.Open)))
      assertEquals(
        controller.decideAll(asked(Wire.Flag(literal = false)), Caller.direct(Principal.Local)).map(_.left),
        Right(Wire.Count(1))
      )
      assertEquals(world.approvals.found(last.id).map(_.state), Right(DecisionState.Open))
    }

  test("bulk approval reports a failed effect as failed instead of counting it as a successful decision"):
    withWorld { world =>
      val row = opened(world)
      val result = controllers(world)
        .decideAll(
          Wire.Bulk(
            decision = Wire.Word("approve"),
            kind = None,
            subject = None,
            ids = Some(Vector(Wire.Id.lift.carried(row.id))),
            note = None,
            dryRun = None,
            limit = None
          ),
          Caller.direct(Principal.Local)
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(result.decided, Vector.empty)
      assertEquals(result.failed.map(_.id), Vector(Wire.Id.lift.carried(row.id)))
      assertEquals(result.left, Wire.Count(0))
      assertEquals(world.approvals.found(row.id).map(_.state), Right(DecisionState.Failed))
    }

object ApprovalServiceContract:
  import munit.Assertions.assertEquals
  final case class World(approvals: ApprovalService, scratch: AgentStateService, shared: SharedTransactor)
  def creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
  def run: AgentRun.Id = AgentRun.Id("approval-run")
  def key: Scratch.Key = Scratch.Key("effect")
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC)
  def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
  def proposal: ApprovalService.Proposed = ApprovalService.Proposed(
    Approval.Kind("article-filter"),
    Subject("article"),
    None,
    None,
    ApprovalService.Payload("{}")
  )

  private object At extends Newtype[Instant, Pure]:
    def of(value: Instant): T = carry(value)

  def effect(
      world: World,
      calls: AtomicInteger,
      failAfterWrite: Boolean = false,
      crash: Boolean = false
  ): ApprovalService.Effects = new ApprovalService.Effects:
    def validate(record: ApprovalService.Record): Either[Problems, Unit] = Right(())
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
      val _ = calls.incrementAndGet()
      world.scratch.put(key, Scratch.Value("1")).flatMap { _ =>
        if crash then throw IllegalArgumentException("crashed after owner write")
        if failAfterWrite then Left(refused) else Right(ApprovalService.Result("applied"))
      }
    def failed(problems: Problems): ApprovalService.Result =
      assertEquals(problems, refused)
      ApprovalService.Result("owner refused")
