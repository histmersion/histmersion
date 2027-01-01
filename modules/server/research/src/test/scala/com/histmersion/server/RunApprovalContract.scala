package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import domain.automation.agents.{
  AgentStateService,
  ApprovalCheckpoint,
  Checkpoint,
  Engine,
  JsonCheckpoint,
  Lease,
  RunApprovals,
  RunService,
  RunState,
  RunSteps,
  Scratch
}
import domain.automation.approvals.{
  ApprovalControllers,
  ApprovalOpening,
  ApprovalService,
  ApprovalSettlement,
  DecisionPolicy,
  DecisionState,
  RunApprovalStore,
  StoredProposals
}
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Caller
import util.database.{SharedMemory, SharedTransactor}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class RunApprovalContract extends FunSuite:
  import RunApprovalContract.*

  protected def withWorld[A](use: World => A): A
  private given Creator = ApprovalServiceContract.creator
  private inline given granted: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def held(world: World): Lease = value(
    world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("approvals:1"), Lease.Ttl(300L))
  )

  private def request(dry: RunJobs.Dry = RunJobs.Dry.No): RunService.Request =
    RunService.Request(RunJobs.Pipeline("approval"), RunJobs.Target("article"), RunJobs.Document("{}"), dry)

  private def effects(): ApprovalService.Effects = new ApprovalService.Effects:
    def validate(record: ApprovalService.Record): Either[Problems, Unit] = Right(())
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
      throw AssertionError("a blocking decision must leave the effect to its run")
    def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("unreadable proposal")

  private def row(world: World): ApprovalService.Record =
    value(world.approvals.snapshot).headOption.getOrElse(fail("no approval"))

  test("blocking decisions survive restart and checkpoint the continuation only after approval"):
    Vector(ApprovalService.Decision.Approve, ApprovalService.Decision.Reject).foreach { decision =>
      withWorld { world =>
        val lease = held(world)
        val running = engine(world, RunApprovalStore(world.approvals))
        val queued = value(running.start(lease, request()))
        assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Waiting)
        assert(world.scratch.found(Scratch.Key("continued")).isLeft)
        assertEquals(world.storage.journal.attempts(queued.row.id), Right(Vector.empty))
        value(running.resumeDue(lease))
        assertEquals(value(world.storage.runs.found(queued.row.id)).state, RunState.Waiting)
        val opened = row(world)
        val _ = value(world.approvals.decide(opened.id, decision, Some(ApprovalService.Note("checked")))(effects()))
        val replacement =
          value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("approvals:2"), Lease.Ttl(300L)))
        val recovered = engine(world, RunApprovalStore(world.approvals))
        value(recovered.reconcile(replacement))
        value(recovered.resumeDue(replacement))
        assertEquals(value(recovered.execute(replacement, queued.row.id)).state, RunState.Done)
        val checkpoints = value(world.storage.journal.attempts(queued.row.id))
        assertEquals(checkpoints.size, if decision == ApprovalService.Decision.Approve then 2 else 1)
        assertEquals(
          world.scratch.found(Scratch.Key("continued")).isRight,
          decision == ApprovalService.Decision.Approve
        )
        assertEquals(value(world.approvals.snapshot).map(_.id), Vector(opened.id))
        assertEquals(value(world.approvals.found(opened.id)).proposed, opened.proposed)
        assert(running.execute(lease, queued.row.id).isLeft)
      }
    }

  test("Q7: master's corrupt blocking payload fails validation and cannot publish its continuation"):
    withWorld { world =>
      val lease = held(world)
      val running = engine(world, RunApprovalStore(world.approvals))
      val queued = value(running.start(lease, request()))
      assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Waiting)
      val opened = row(world)
      assertEquals(
        value(
          world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(
            ApprovalSettlement(StoredProposals(), Vector.empty, ResearchAnswers())
          )
        ).state,
        DecisionState.Failed
      )
      assertEquals(value(world.approvals.found(opened.id)).proposed, opened.proposed)
      assertEquals(
        value(world.approvals.found(opened.id)).result,
        Some(
          ApprovalService.Result.lift.carried(
            ResearchAnswers().wire(ApprovalService.Refused.Unreadable(opened.id)).text
          )
        )
      )
      value(running.resumeDue(lease))
      assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Done)
      assert(world.scratch.found(Scratch.Key("continued")).isLeft)
      val attempt = value(world.storage.journal.attempts(queued.row.id)).head
      assertEquals(
        ApprovalCheckpoint.codec.read(attempt.checkpoint.output).map(_.approved),
        Right(RunApprovals.Approved.no)
      )
    }

  test("a decision between opening and waiting is recovered without a wake-up"):
    withWorld { world =>
      val base = RunApprovalStore(world.approvals)
      val settlement = effects()
      val early = new RunApprovals:
        def manual(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
            Creator
        ): Either[Problems, ApprovalService.Record] = base.manual(run, seq, proposed)
        def open(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
            creator: Creator
        ): Either[Problems, ApprovalService.Record] =
          base.open(run, seq, proposed)(using creator).flatMap { opened =>
            world.approvals
              .decide(opened.id, ApprovalService.Decision.Approve, Some(ApprovalService.Note("zzagent race")))(
                settlement
              )(using Granted.ResearchWrite(Principal.Local), creator)
              .map(_ => opened)
          }
        def ready(run: RunService.Record): Either[Problems, Boolean] = base.ready(run)
        def close(run: RunService.Record)(using Creator): Either[Problems, Unit] = base.close(run)
      val lease = held(world)
      val proposer = Creator.Automated(
        Creator.Part.Known(Creator.Plugin("engine")),
        Creator.Part.Known(Creator.Workflow("enrich-source")),
        Creator.Part.Known(Creator.Agent.RunModels(None)),
        Creator.Part.Known(Creator.Surface.Internal)
      )
      val running = engine(world, early, proposer)
      val queued = value(running.start(lease, request()))
      assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Waiting)
      assertEquals(row(world).creator, proposer)
      assertEquals(queued.row.creator, ApprovalServiceContract.creator)
      val recovered = engine(world, base)
      value(recovered.resumeDue(lease))
      assertEquals(value(recovered.execute(lease, queued.row.id)).state, RunState.Done)
      val attempt = value(world.storage.journal.attempts(queued.row.id)).head
      assertEquals(
        ApprovalCheckpoint.codec.read(attempt.checkpoint.output),
        Right(
          RunApprovals.Decided(
            approved = RunApprovals.Approved.yes,
            approval = Some(row(world).id),
            note = Some(ApprovalService.Note("zzagent race"))
          )
        )
      )
      val capture = AutomationLedger
        .blocks(DataOracle.resource("m9/frozen/automation/runs/AgentEngineSuite.txt"))
        .find(_._1 == "a blocking approval decided between being opened and the run's move to waiting is not lost")
        .getOrElse(fail("missing approval race capture"))
        ._2
        .linesIterator
        .toVector
      val expected =
        DataOracle.json(capture.find(_.startsWith("approvals ")).getOrElse(fail("missing approval row")).drop(10))
      val actual = ApprovalReplayContract.actual(row(world))
      assertEquals(
        actual,
        actual.keysIterator.map(key => key -> ApprovalReplayContract.canonical(DataOracle.field(expected, key))).toMap
      )
      ApprovalReplayContract.assertCurrent(
        "a blocking approval decided between being opened and the run's move to waiting is not lost",
        Vector(row(world))
      )
      val recorded = DataOracle.json(attempt.checkpoint.output.shown)
      val output = Json.obj(
        "approval" -> Json.fromString("ID"),
        "approved" -> DataOracle.field(recorded, "approved"),
        "note" -> DataOracle.field(recorded, "note")
      )
      val step =
        DataOracle.json(capture.find(_.startsWith("agent_steps ")).getOrElse(fail("missing checkpoint row")).drop(12))
      assertEquals(
        ApprovalReplayContract.canonical(output),
        ApprovalReplayContract.canonical(DataOracle.field(step, "output"))
      )
    }

  test("cancelling a waiting run rejects its open approval in the same transaction"):
    withWorld { world =>
      val lease = held(world)
      val running = engine(world, RunApprovalStore(world.approvals))
      val queued = value(running.start(lease, request()))
      assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Waiting)
      val opened = row(world)
      val refused = world.shared.atomically {
        val _ = value(running.control(lease, queued.row.id, Engine.Action.Cancel, Engine.Budget.unchanged))
        Left(ApprovalServiceContract.refused)
      }
      assertEquals(refused, Left(ApprovalServiceContract.refused))
      assertEquals(value(world.storage.runs.found(queued.row.id)).state, RunState.Waiting)
      assertEquals(world.approvals.found(opened.id), Right(opened))
      assertEquals(
        value(running.control(lease, queued.row.id, Engine.Action.Cancel, Engine.Budget.unchanged)).state,
        RunState.Cancelled
      )
      assertEquals(value(world.approvals.found(opened.id)).state, DecisionState.Rejected)
      assert(world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(effects()).isLeft)
      value(running.resumeDue(lease))
      assertEquals(value(world.storage.runs.found(queued.row.id)).state, RunState.Cancelled)
      assert(world.scratch.found(Scratch.Key("continued")).isLeft)
    }

  test("dry approval steps open nothing and retain the skipped proposal and owner write"):
    withWorld { world =>
      val lease = held(world)
      val running = engine(world, RunApprovalStore(world.approvals))
      val queued = value(running.start(lease, request(RunJobs.Dry.Yes)))
      assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Done)
      assertEquals(world.approvals.snapshot, Right(Vector.empty))
      assert(world.scratch.found(Scratch.Key("continued")).isLeft)
      val attempts = value(world.storage.journal.attempts(queued.row.id))
      assertEquals(attempts.size, 2)
      assert(attempts.forall(_.wouldWrite.nonEmpty))
    }

  test("cancellation winning after a ready read neither requeues the run nor fails the worker tick"):
    withWorld { world =>
      val lease = held(world)
      val base = RunApprovalStore(world.approvals)
      val initial = engine(world, base)
      val queued = value(initial.start(lease, request()))
      assertEquals(value(initial.execute(lease, queued.row.id)).state, RunState.Waiting)
      val _ = value(world.approvals.decide(row(world).id, ApprovalService.Decision.Approve, None)(effects()))
      val raced = new RunApprovals:
        def manual(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
            Creator
        ): Either[Problems, ApprovalService.Record] = base.manual(run, seq, proposed)
        def open(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
            Creator
        ): Either[Problems, ApprovalService.Record] = base.open(run, seq, proposed)
        def ready(run: RunService.Record): Either[Problems, Boolean] = base.ready(run).flatMap { answer =>
          world.storage.runs
            .transition(lease, run.row.id, expected = RunState.Waiting, to = RunState.Cancelled)(using run.row.creator)
            .map(_ => answer)
        }
        def close(run: RunService.Record)(using Creator): Either[Problems, Unit] = base.close(run)
      val recovered = engine(world, raced)
      assertEquals(recovered.resumeDue(lease), Right(()))
      assertEquals(value(world.storage.runs.found(queued.row.id)).state, RunState.Cancelled)
      assertEquals(recovered.pending, Right(Vector.empty))
      assertEquals(row(world).state, DecisionState.Approved)
      assert(world.scratch.found(Scratch.Key("continued")).isLeft)
    }

  Vector(Set(Grant.ResearchWrite.name), Set.empty[Grant.Name]).foreach { permissions =>
    Vector(Some(RunJobs.Origin("person")), Some(RunJobs.Origin("manager")), None).foreach { origin =>
      test(
        s"automatic blocking decision: research grant ${permissions.nonEmpty}, origin ${origin.fold("none")(_.shown)}"
      ):
        withWorld { world =>
          val authorizer = Authorizer(new Authorizer.Policy:
            def permits(principal: Principal): Set[Grant.Name] = permissions)
          val policy = Live.fixed(
            DecisionPolicy(automatic = Set(proposal.kind), held = Set.empty, authority = Set.empty, autoWait = None)
          )
          val store =
            RunApprovalStore(world.approvals, Some(ApprovalOpening(world.approvals, effects(), authorizer, policy)))
          val running = engine(world, store)
          val lease = held(world)
          val queued = value(
            running.start(
              lease,
              request().modify(_.starter).setTo(Some(Principal.Local)).modify(_.specification.origin).setTo(origin)
            )
          )
          val automatic = permissions.contains(Grant.ResearchWrite.name) && origin.contains(RunJobs.Origin("person"))
          assertEquals(
            value(running.execute(lease, queued.row.id)).state,
            if automatic then RunState.Done else RunState.Waiting
          )
          assertEquals(row(world).state, if automatic then DecisionState.Approved else DecisionState.Open)
          assertEquals(
            ApprovalService.Result.actor(row(world).result),
            if automatic then OpenWork.Actor.Agents else OpenWork.Actor.Owner
          )
          assertEquals(world.scratch.found(Scratch.Key("continued")).isRight, automatic)
        }
    }
  }

  test("an explicitly manual checkpoint waits despite automatic policy, and dry mode opens no approval"):
    Vector(RunJobs.Dry.No, RunJobs.Dry.Yes).foreach { dry =>
      withWorld { world =>
        val authorizer = Authorizer(new Authorizer.Policy:
          def permits(principal: Principal): Set[Grant.Name] = Set(Grant.ResearchWrite.name))
        val policy = Live.fixed(
          DecisionPolicy(automatic = Set(proposal.kind), held = Set.empty, authority = Set.empty, autoWait = None)
        )
        val store =
          RunApprovalStore(world.approvals, Some(ApprovalOpening(world.approvals, effects(), authorizer, policy)))
        val running = engine(world, store, mode = RunApprovals.Mode.Manual)
        val lease = held(world)
        val queued = value(
          running.start(
            lease,
            request(dry)
              .modify(_.starter)
              .setTo(Some(Principal.Local))
              .modify(_.specification.origin)
              .setTo(Some(RunJobs.Origin("person")))
          )
        )
        val settled = value(running.execute(lease, queued.row.id))
        assert(world.scratch.found(Scratch.Key("continued")).isLeft)
        if dry == RunJobs.Dry.Yes then
          assertEquals(settled.state, RunState.Done)
          assertEquals(value(world.approvals.snapshot), Vector.empty)
          assertEquals(value(world.storage.journal.attempts(queued.row.id)).count(_.wouldWrite.nonEmpty), 2)
        else
          assertEquals(settled.state, RunState.Waiting)
          assertEquals(row(world).state, DecisionState.Open)
          val _ = value(world.approvals.decide(row(world).id, ApprovalService.Decision.Approve, None)(effects()))
          value(running.resumeDue(lease))
          assertEquals(value(running.execute(lease, queued.row.id)).state, RunState.Done)
          assert(world.scratch.found(Scratch.Key("continued")).isRight)
      }
    }

  test("bulk decisions use creation time before identity when the injected clock moves backwards"):
    withWorld { world =>
      val proposed = ApprovalService.Proposed(
        Approval.Kind("article-plan"),
        Subject("article"),
        None,
        None,
        ApprovalService.Payload("{}")
      )
      val first = value(world.approvals.open(proposed))
      world.clock.advance(-1L)
      val earlier = value(world.approvals.open(proposed))
      val controller = ApprovalControllers(
        world.approvals,
        StoredProposals(),
        ApprovalService.Runs.unavailable,
        Vector.empty,
        Live.fixed(DecisionPolicy(Set.empty, Set.empty, Set.empty, None)),
        Live.fixed(
          ApprovalService.Limits(ApprovalService.Size(2), ApprovalService.Size(2), ApprovalService.Size(2000))
        ),
        ResearchAnswers(),
        ApprovalControllers.Outlook.none,
        world.clock
      )
      val answer = value(
        controller.decideAll(
          Wire.Bulk(
            decision = Wire.Word("reject"),
            kind = Some(Wire.Word("article-plan")),
            subject = None,
            ids = None,
            note = None,
            dryRun = Some(Wire.Flag(literal = true)),
            limit = Some(Wire.Count(1))
          ),
          Caller.direct(Principal.Local)
        )
      )
      assertEquals(answer.decided, Vector(Wire.Id.lift.carried(earlier.id)))
      assertEquals(world.approvals.found(first.id), Right(first))
      assertEquals(world.approvals.found(earlier.id), Right(earlier))
    }

object RunApprovalContract:
  private def proposal: ApprovalService.Proposed = ApprovalService.Proposed(
    Approval.Kind("article-publish"),
    Subject("zzagent2019_tin"),
    None,
    None,
    ApprovalService.Payload("{\"zz\":1}")
  )

  private def engine(
      world: World,
      store: RunApprovals,
      proposer: Creator = ApprovalServiceContract.creator,
      mode: RunApprovals.Mode = RunApprovals.Mode.Configured
  ): Engine =
    val programs = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("approval"))
      override def queued(record: RunService.Record): Either[Problems, Option[Engine.Admission]] =
        munit.Assertions.assertEquals(record.state, RunState.Queued)
        Right(None)
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        steps
          .approval(Checkpoint.Name("publish"), ApprovalCheckpoint.codec, proposal, mode = mode)(using proposer)
          .flatMap { decision =>
            if decision.approved == RunApprovals.Approved.no then Right(())
            else
              steps
                .code(Checkpoint.Name("apply"), JsonCheckpoint.of[Scratch.Value]) { writes =>
                  writes.write(Checkpoint.Output("{\"article\":\"written\"}"))(
                    world.scratch.put(Scratch.Key("continued"), Scratch.Value("1")).map(_.value)
                  )(Scratch.Value("dry"))
                }
                .map(_ => ())
          }
    Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ResearchAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording()),
      RunSupervisorFixture.watchdog,
      approvals = Some(store)
    )

  final case class World(
      storage: RunStorage,
      approvals: ApprovalService,
      scratch: AgentStateService,
      shared: SharedTransactor,
      clock: LeaseServiceContract.Moving
  )
