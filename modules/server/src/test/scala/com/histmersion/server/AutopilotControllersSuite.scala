package com.histmersion
package server

import api.automation.autopilot.AutopilotInfo
import domain.automation.agents.Checkpoint
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.autopilot.{
  AutoDecisions,
  AutopilotControllers,
  AutopilotPolicy,
  AutopilotProgress,
  AutopilotService,
  CheckedDecisions
}
import domain.automation.managers.{Cron, Manager, ManagerService, ManagerState}
import domain.automation.subjects.{AgentRun, Approval, Goal}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.{DatabaseProblem, SharedMemory}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class AutopilotControllersSuite extends FunSuite:
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  final private case class World(
      controllers: AutopilotControllers,
      managers: ManagerService,
      autopilot: AutopilotService
  )

  private def world: World =
    val memory = SharedMemory()
    val clock = TestComposition.clock
    val managers = ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.none(memory), clock)
    val autopilot = AutopilotService.InMemory(memory.cell(AutopilotService.Record.off), clock)
    val approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock)
    val settings = AutopilotControllers.Settings(
      CheckedDecisionsContract.rules(AutoDecisions.Mode.Automatic, perDay = 5),
      AutopilotPolicy.Hour(7)
    )
    World(
      AutopilotControllers(
        autopilot,
        managers,
        approvals,
        CheckedDecisions.Goals.unranked,
        AutopilotProgress.Goals.none,
        AutopilotControllers.Ingests.none,
        Live.fixed(settings),
        clock,
        memory
      ),
      managers,
      autopilot
    )

  private def created(world: World, id: String, kind: String, state: Manager.State): Unit =
    val _ = ok(
      world.managers.create(
        ManagerService.Created(
          Manager.Id.lift.carried(Names.of(id)),
          ManagerKindDefinition.Kind.lift.carried(Names.of(kind)),
          Option.empty[Goal.Slug],
          state,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          Option.empty[Cron.Text],
          Option.empty[Cron.Time]
        )
      )
    )

  private def state(world: World, id: String): Manager.State =
    ok(world.managers.found(Manager.Id.lift.carried(Names.of(id)))).state

  private def choose(world: World, mode: String): Either[Problems, AutopilotInfo] =
    world.controllers.chosen(AutopilotInfo.Choice(AutopilotInfo.Mode.lift.carried(Names.of(mode)), None))

  test("pause pauses exactly the active goal managers it runs; working resumes exactly those"):
    val here = world
    created(here, id = "seed:goal-a", kind = "seed", Manager.State.Active)
    created(here, id = "watch:goal-a", kind = "watch", Manager.State.Active)
    created(here, id = "watch:goal-b", kind = "watch", Manager.State.Paused)
    created(here, id = "review", kind = "review", Manager.State.Active)
    val paused = ok(choose(here, "pause"))
    assertEquals(paused.mode, AutopilotInfo.Mode("pause"))
    assertEquals(paused.paused, Vector(AutopilotInfo.Text("seed:goal-a"), AutopilotInfo.Text("watch:goal-a")))
    assertEquals(
      Vector("seed:goal-a", "watch:goal-a", "watch:goal-b", "review").map(state(here, _)),
      Vector(Manager.State.Paused, Manager.State.Paused, Manager.State.Paused, Manager.State.Active)
    )
    val _ = ok(
      here.managers.moved(
        Manager.Id("watch:goal-a"),
        expected = Manager.State.Paused,
        to = Manager.State.Stopped,
        pauseRuns = Manager.PauseRuns(literal = false)
      )
    )
    val working = ok(choose(here, "working"))
    assertEquals((working.mode, working.paused), (AutopilotInfo.Mode("working"), Vector.empty))
    assertEquals(
      Vector("seed:goal-a", "watch:goal-a", "watch:goal-b").map(state(here, _)),
      Vector(Manager.State.Active, Manager.State.Stopped, Manager.State.Paused)
    )

  test("M1: a second pause keeps the managers the first one paused, and working resumes them"):
    val here = world
    created(here, id = "seed:goal-a", kind = "seed", Manager.State.Active)
    created(here, id = "watch:goal-a", kind = "watch", Manager.State.Active)
    val _ = ok(choose(here, "pause"))
    val again = ok(choose(here, "pause"))
    assertEquals(again.paused, Vector(AutopilotInfo.Text("seed:goal-a"), AutopilotInfo.Text("watch:goal-a")))
    val _ = ok(choose(here, "working"))
    assertEquals(
      Vector("seed:goal-a", "watch:goal-a").map(state(here, _)),
      Vector(Manager.State.Active, Manager.State.Active)
    )

  test("finish drains and records who; an unknown mode is refused and changes nothing"):
    val here = world
    val finished = ok(choose(here, "finish"))
    assertEquals(finished.mode, AutopilotInfo.Mode("finish"))
    assert(finished.drainSince.nonEmpty, finished.toString)
    assertEquals(finished.changedBy, Some(AutopilotInfo.Text("person")))
    val before = ok(here.autopilot.current)
    assert(choose(here, "sometimes").left.exists(_.toVector.exists {
      case AutopilotControllers.Refused.UnknownMode(_) => true
      case _                                           => false
    }))
    assertEquals(ok(here.autopilot.current), before)

  test("the status lists each checked kind with its mode, today's cap and the digest hour"):
    val shown = ok(world.controllers.shown)
    assertEquals(
      shown.decisions.map(found => (found.kind, found.mode, found.capToday)),
      Vector("article-plan", "goal-plan", "article-publish").map(kind =>
        (AutopilotInfo.Text.lift.carried(Names.of(kind)), AutopilotInfo.Mode("checked"), AutopilotInfo.Count(5))
      )
    )
    assertEquals((shown.mode, shown.digestHour), (AutopilotInfo.Mode("pause"), AutopilotInfo.Count(7)))
    assertEquals(shown.cadences.map(_.last), Vector(None, None, None, None))

  test("the status reads the open and today's approvals, never the whole approval history"):
    val memory = SharedMemory()
    val clock = TestComposition.clock
    val settings = AutopilotControllers.Settings(
      CheckedDecisionsContract.rules(AutoDecisions.Mode.Automatic, perDay = 5),
      AutopilotPolicy.Hour(7)
    )
    val controllers = AutopilotControllers(
      AutopilotService.InMemory(memory.cell(AutopilotService.Record.off), clock),
      ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.none(memory), clock),
      HistoryRefused(ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock)),
      CheckedDecisions.Goals.unranked,
      AutopilotProgress.Goals.none,
      AutopilotControllers.Ingests.none,
      Live.fixed(settings),
      clock,
      memory
    )
    assert(controllers.shown.isRight, controllers.shown.toString)

  final private class HistoryRefused(inner: ApprovalService) extends ApprovalService:
    def open(proposed: ApprovalService.Proposed)(using Creator): Either[Problems, ApprovalService.Record] =
      inner.open(proposed)
    def propose(proposed: ApprovalService.Proposed, policy: DecisionPolicy)(effects: ApprovalService.Effects)(using
        Granted[Permission.ResearchWrite],
        Creator
    ): Either[Problems, ApprovalService.Record] = inner.propose(proposed, policy)(effects)
    def found(id: Approval.Id): Either[Problems, ApprovalService.Record] = inner.found(id)
    def snapshot: Either[Problems, Vector[ApprovalService.Record]] =
      Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
    def pending(since: ApprovalService.At): Either[Problems, Vector[ApprovalService.Record]] = inner.pending(since)
    def tally: Either[Problems, ApprovalService.Tally] = inner.tally
    def forRun(run: AgentRun.Id): Either[Problems, Vector[ApprovalService.Record]] = inner.forRun(run)
    def forStep(run: AgentRun.Id, seq: Checkpoint.Seq): Either[Problems, Option[ApprovalService.Record]] =
      inner.forStep(run, seq)
    def decide(id: Approval.Id, decision: ApprovalService.Decision, note: Option[ApprovalService.Note])(
        effects: ApprovalService.Effects
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Record] =
      inner.decide(id, decision, note)(effects)
    def closeForRun(run: AgentRun.Id, why: ApprovalService.Result)(using
        Creator
    ): Either[Problems, Vector[ApprovalService.Record]] = inner.closeForRun(run, why)

  private object Names extends Newtype[String, Pure]:
    def of(raw: String): T = carry(raw)
