package com.histmersion
package domain.automation.autopilot

import domain.automation.agents.Engine
import domain.automation.managers.Manager

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AutopilotSwitchLawSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private val change = AutopilotService.Change(AutopilotService.At.now(clock), AutopilotService.By("owner"))
  private val seed = Manager.Id("seed:goal-a")
  private val watch = Manager.Id("watch:goal-a")

  private def switched(record: AutopilotService.Record, to: AutopilotService.Mode, paused: Vector[Manager.Id]) =
    AutopilotService.Record.switched(record, to, paused, change)

  test("M1: a second pause keeps the managers the first one paused"):
    val first = switched(AutopilotService.Record.off, AutopilotService.Mode.Pause, Vector(seed, watch))
    val second = switched(first, AutopilotService.Mode.Pause, Vector.empty)
    assertEquals(second.paused, Vector(seed, watch))
    assertEquals(second.mode, AutopilotService.Mode.Pause)

  test("M1: pausing again with one more manager adds it once, in order"):
    val first = switched(AutopilotService.Record.off, AutopilotService.Mode.Pause, Vector(seed))
    val second = switched(first, AutopilotService.Mode.Pause, Vector(watch, seed))
    assertEquals(second.paused, Vector(seed, watch))

  test("M2: the engine sees a drain from the moment it is recorded until it is lifted, drained included"):
    val working = switched(AutopilotService.Record.off, AutopilotService.Mode.Working, Vector.empty)
    val draining = switched(working, AutopilotService.Mode.Finish, Vector.empty)
    val drained = AutopilotService.Record.settled(
      draining,
      queued = AutoDecisions.Count(0),
      running = AutoDecisions.Count(0),
      at = AutopilotService.At.now(clock)
    )
    assertEquals(drained.drainage, AutoDecisions.Drainage.Drained)
    assertEquals(
      Vector(AutopilotService.Record.off, working, draining, drained).map(AutopilotDrain.of),
      Vector(
        Engine.Drain.Standing.Working,
        Engine.Drain.Standing.Working,
        Engine.Drain.Standing.Draining,
        Engine.Drain.Standing.Draining
      )
    )
    assertEquals(
      AutopilotDrain.of(switched(drained, AutopilotService.Mode.Working, Vector.empty)),
      Engine.Drain.Standing.Working
    )

  test("M1: working or finishing hands the paused managers back and forgets them"):
    val off = switched(AutopilotService.Record.off, AutopilotService.Mode.Pause, Vector(seed, watch))
    assertEquals(switched(off, AutopilotService.Mode.Working, Vector.empty).paused, Vector.empty)
    assertEquals(switched(off, AutopilotService.Mode.Finish, Vector.empty).paused, Vector.empty)
