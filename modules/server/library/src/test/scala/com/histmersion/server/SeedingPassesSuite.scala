package com.histmersion
package server

import config.settings.Layers
import domain.automation.autopilot.{AutoDecisions, AutopilotService}
import domain.automation.workflows.Housework
import domain.kernel.problem.Problems
import domain.library.managers.Seeding
import util.http.Http
import util.runtime.Graph

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class SeedingPassesSuite extends FunSuite:
  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def facts(switch: AutopilotService.Switch, drainage: AutoDecisions.Drainage): Housework.Facts =
    Housework.Facts(
      now = AutopilotService.At.now(TestLibraryDefaults.clock),
      last = None,
      switch = switch,
      drainage = drainage,
      quiet = Housework.Quiet.Idle
    )

  private def working: Housework.Facts = facts(AutopilotService.Switch.On, AutoDecisions.Drainage.Working)

  test("the shipped scheduler block seeds two goals a tick, each at most daily, five works a goal"):
    given Http = TestLibraryDefaults.offline
    val layers = Layers
      .of(TestLibraryDefaults.bundled, Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val graph = Graph[Layers, Http^{}](layers, TestLibraryDefaults.clock)
    assertEquals(
      ok(LibraryComposition.seedSettings(graph)).current,
      Seeding.Settings(
        goalsPerTick = Seeding.Count(2),
        everyHours = Seeding.Hours(24),
        ingestPerGoal = Seeding.Count(5)
      )
    )

  test("a user file with a negative seeding count is refused at the config boundary"):
    given Http = TestLibraryDefaults.offline
    val layers = Layers
      .of(TestLibraryDefaults.bundled, Layers.UserFile.none, Map.empty)
      .flatMap(_.withUserText("histmersion.agents.scheduler.seed-goals-per-tick = -2"))
      .fold(problem => fail(problem.toString), identity)
    assert(LibraryComposition.seedSettings(Graph[Layers, Http^{}](layers, TestLibraryDefaults.clock)).isLeft)

  test("seeding is due only with the autopilot on and not draining"):
    val passes = SeedingPasses()
    assertEquals(passes.due(working), Housework.Due.Now)
    assertEquals(passes.due(facts(AutopilotService.Switch.Off, AutoDecisions.Drainage.Working)), Housework.Due.Later)
    assertEquals(passes.due(facts(AutopilotService.Switch.On, AutoDecisions.Drainage.Draining)), Housework.Due.Later)
    assertEquals(passes.due(facts(AutopilotService.Switch.On, AutoDecisions.Drainage.Drained)), Housework.Due.Later)

  test("a pass runs off the tick, once at a time; the worker takes it with the tick's time and frees the next"):
    val passes = SeedingPasses()
    val started = ok(passes.run(working))
    assertEquals(started, Housework.Done.Enqueued(Housework.Note("seeding of sourceless goals started")))
    assertEquals(
      passes.due(working),
      Housework.Due.Waits(Housework.Note("the seeding of sourceless goals is still running"))
    )
    assertEquals(
      ok(passes.run(working)),
      Housework.Done.Written(Housework.Note("the seeding of sourceless goals is still running"))
    )
    val seen = AtomicReference(Vector.empty[AutopilotService.At])
    passes.next(new SeedingPasses.Work:
      def seeded(now: AutopilotService.At): Unit =
        val _ = seen.updateAndGet(_ :+ now))
    assertEquals(seen.get(), Vector(working.now))
    assertEquals(passes.due(working), Housework.Due.Now)
