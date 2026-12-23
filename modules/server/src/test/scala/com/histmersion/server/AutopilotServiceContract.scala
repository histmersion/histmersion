package com.histmersion
package server

import domain.automation.autopilot.{AutoDecisions, AutopilotService}
import domain.automation.managers.Manager
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

abstract class AutopilotServiceContract extends FunSuite:
  import AutopilotServiceContract.*

  protected def withAutopilot[A](clock: Clock)(use: AutopilotService => A): A

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def by: AutopilotService.By = AutopilotService.By("person")

  test("an autopilot never switched is off, with nothing paused, no drain and no cadence"):
    withAutopilot(Ticking()) { autopilot =>
      val record = ok(autopilot.current)
      assertEquals(record.mode, AutopilotService.Mode.Pause)
      assertEquals(record.paused, Vector.empty)
      assertEquals(record.changed, None)
      assertEquals(record.drain, None)
      assertEquals(record.cadences, AutopilotService.Cadences.none)
    }

  test("off remembers exactly the managers it paused, and working again clears them"):
    withAutopilot(Ticking()) { autopilot =>
      val paused = Vector(Manager.Id("seed:goal-a"), Manager.Id("watch:goal-a"))
      val _ = ok(autopilot.switched(AutopilotService.Mode.Working, Vector.empty, by))
      val off = ok(autopilot.switched(AutopilotService.Mode.Pause, paused, by))
      assertEquals(off.mode, AutopilotService.Mode.Pause)
      assertEquals(ok(autopilot.current).paused, paused)
      val on = ok(autopilot.switched(AutopilotService.Mode.Working, Vector.empty, by))
      assertEquals(on.mode, AutopilotService.Mode.Working)
      assertEquals(ok(autopilot.current).paused, Vector.empty)
      assertEquals(ok(autopilot.current).changed.map(_.by), Some(by))
    }

  test("finish drains: drained is recorded once, when nothing is queued or running, and working lifts it"):
    val clock = Ticking()
    withAutopilot(clock) { autopilot =>
      val finish = ok(autopilot.switched(AutopilotService.Mode.Finish, Vector.empty, by))
      assertEquals(finish.mode, AutopilotService.Mode.Finish)
      assertEquals(finish.drainage, AutoDecisions.Drainage.Draining)
      val busy = ok(autopilot.settled(queued = Raw.count(1), running = Raw.count(0)))
      assertEquals(busy.drained, None)
      clock.advance(Duration.ofMinutes(5))
      val drained = ok(autopilot.settled(queued = Raw.count(0), running = Raw.count(0)))
      assert(drained.drained.nonEmpty, drained)
      clock.advance(Duration.ofMinutes(5))
      val again = ok(autopilot.settled(queued = Raw.count(0), running = Raw.count(0)))
      assertEquals(again.drained, drained.drained)
      clock.advance(Duration.ofMinutes(5))
      val since = ok(autopilot.switched(AutopilotService.Mode.Finish, Vector.empty, by)).drain.map(_.at)
      assertEquals(since, finish.drain.map(_.at))
      val working = ok(autopilot.switched(AutopilotService.Mode.Working, Vector.empty, by))
      assertEquals((working.drain, working.drained), (None, None))
      assertEquals(ok(autopilot.current).drainage, AutoDecisions.Drainage.Working)
    }

  test("cadence stamps are kept apart and survive a switch"):
    val clock = Ticking()
    withAutopilot(clock) { autopilot =>
      val ensured = ok(autopilot.stamped(AutopilotService.Cadence.Ensure)).cadences.ensure
      clock.advance(Duration.ofHours(1))
      val backedUp = ok(autopilot.stamped(AutopilotService.Cadence.Backup)).cadences.backup
      val _ = ok(autopilot.switched(AutopilotService.Mode.Working, Vector.empty, by))
      val record = ok(autopilot.current)
      assertEquals(record.cadences.ensure, ensured)
      assertEquals(record.cadences.backup, backedUp)
      assertEquals((record.cadences.lint, record.cadences.digest), (None, None))
      assert(ensured != backedUp)
    }

object AutopilotServiceContract:
  final class Ticking extends Clock:
    private val now = AtomicReference(Instant.parse("2026-12-20T09:00:00Z"))
    def advance(by: Duration): Unit =
      val _ = now.getAndUpdate(_.plus(by))
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant: Instant = now.get()

  object Raw extends Newtype[Int, Pure]:
    def count(value: Int): AutoDecisions.Count = AutoDecisions.Count.lift.carried(carry(value))
