package com.histmersion
package server

import domain.automation.autopilot.{AutopilotPolicy, AutopilotService, Housekeeper}
import domain.automation.workflows.Housework
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

abstract class HouseworkContract extends FunSuite:
  import HouseworkContract.*

  protected def withAutopilot[A](clock: Clock)(use: AutopilotService => A): A

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def working(autopilot: AutopilotService): Unit =
    val _ = ok(autopilot.switched(AutopilotService.Mode.Working, Vector.empty, AutopilotService.By("person")))

  test("off, periodic housework never runs and nothing is stamped"):
    val clock = AutopilotServiceContract.Ticking()
    withAutopilot(clock) { autopilot =>
      val backup = Periodic(Housework.Name("backup"), AutopilotService.Cadence.Backup, Raw.hours(24))
      val turns = ok(Housekeeper(autopilot, Vector(backup), Housework.Busy.never, clock).round)
      assertEquals(turns, Vector.empty)
      assertEquals(backup.runs.get(), 0)
      assertEquals(ok(autopilot.current).cadences.backup, None)
    }

  test("due periodic housework is stamped as started before it runs, so a failure waits a whole period"):
    val clock = AutopilotServiceContract.Ticking()
    withAutopilot(clock) { autopilot =>
      working(autopilot)
      val backup = Periodic(
        Housework.Name("backup"),
        AutopilotService.Cadence.Backup,
        Raw.hours(24),
        fails = true,
        probe = () => autopilot.current.exists(_.cadences.backup.nonEmpty)
      )
      val keeper = Housekeeper(autopilot, Vector(backup), Housework.Busy.never, clock)
      val first = ok(keeper.round)
      assertEquals(first.map(name), Vector(Housework.Name("backup")))
      assert(first.forall(failed), first)
      val stamped = ok(autopilot.current).cadences.backup
      assert(stamped.nonEmpty, stamped)
      assertEquals(backup.stampedFirst.get(), Some(true))
      clock.advance(Duration.ofHours(23))
      assertEquals(ok(keeper.round), Vector.empty)
      clock.advance(Duration.ofHours(1))
      assertEquals(ok(keeper.round).map(name), Vector(Housework.Name("backup")))
      assertEquals(backup.runs.get(), 2)
    }

  test("busy, due housework waits with the reason, is not stamped, and runs once it is quiet"):
    val clock = AutopilotServiceContract.Ticking()
    withAutopilot(clock) { autopilot =>
      working(autopilot)
      val lint = Periodic(Housework.Name("lint"), AutopilotService.Cadence.Lint, Raw.hours(24))
      val why = Housework.Note("a backup is still running")
      val state = AtomicReference[Housework.Quiet](Housework.Quiet.Busy(why))
      val busy = new Housework.Busy:
        def quiet: Housework.Quiet = state.get()
      val keeper = Housekeeper(autopilot, Vector(lint), busy, clock)
      assertEquals(ok(keeper.round), Vector(Housekeeper.Turn.Waited(Housework.Name("lint"), why)))
      assertEquals((lint.runs.get(), ok(autopilot.current).cadences.lint), (0, None))
      state.set(Housework.Quiet.Idle)
      val ran = ok(keeper.round)
      assertEquals(
        ran,
        Vector(Housekeeper.Turn.Started(Housework.Name("lint"), Housework.Done.Enqueued(Housework.Note("lint"))))
      )
      assert(ok(autopilot.current).cadences.lint.nonEmpty)
    }

  test("each-tick housework runs every round, draining or not, and stamps nothing"):
    val clock = AutopilotServiceContract.Ticking()
    withAutopilot(clock) { autopilot =>
      val _ = ok(autopilot.switched(AutopilotService.Mode.Finish, Vector.empty, AutopilotService.By("person")))
      val runs = AtomicInteger(0)
      val lasts = AtomicReference(Vector.empty[Option[AutopilotService.At]])
      val drain = new Housework:
        def name: Housework.Name = Housework.Name("ingest-backlog")
        def cadence: Housework.Cadence = Housework.Cadence.EachTick
        def due(facts: Housework.Facts): Housework.Due =
          val _ = lasts.updateAndGet(_ :+ facts.last)
          Housework.Due.Now
        def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
          val _ = runs.incrementAndGet()
          Right(Housework.Done.Written(Housework.Note("drained")))
      val keeper = Housekeeper(autopilot, Vector(drain), Housework.Busy.never, clock)
      val _ = ok(keeper.round)
      val _ = ok(keeper.round)
      assertEquals(runs.get(), 2)
      assertEquals(lasts.get(), Vector(None, None))
      assertEquals(ok(autopilot.current).cadences, AutopilotService.Cadences.none)
    }

  test("one housework's failure does not stop the next, and every turn keeps its order"):
    val clock = AutopilotServiceContract.Ticking()
    withAutopilot(clock) { autopilot =>
      working(autopilot)
      val backup = Periodic(Housework.Name("backup"), AutopilotService.Cadence.Backup, Raw.hours(24), fails = true)
      val lint = Periodic(Housework.Name("lint"), AutopilotService.Cadence.Lint, Raw.hours(24))
      val turns = ok(Housekeeper(autopilot, Vector(backup, lint), Housework.Busy.never, clock).round)
      assertEquals(turns.map(name), Vector(Housework.Name("backup"), Housework.Name("lint")))
      assertEquals(turns.map(failed), Vector(true, false))
      val cadences = ok(autopilot.current).cadences
      assert(cadences.backup.nonEmpty && cadences.lint.nonEmpty, cadences)
    }

object HouseworkContract:
  enum Refused extends Problem derives CanEqual:
    case Scripted
    def outcome: Outcome = Outcome.Fault

  final class Periodic(
      val name: Housework.Name,
      stamp: AutopilotService.Cadence,
      every: AutopilotPolicy.Hours,
      fails: Boolean = false,
      probe: () => Boolean = () => true
  ) extends Housework:
    val runs = AtomicInteger(0)
    val stampedFirst = AtomicReference(Option.empty[Boolean])
    def cadence: Housework.Cadence = Housework.Cadence.Stamped(stamp)
    def due(facts: Housework.Facts): Housework.Due = Housework.periodic(facts, every)
    def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
      val _ = runs.incrementAndGet()
      val _ = stampedFirst.compareAndSet(None, Some(probe()))
      if fails then Left(NonEmptyVector.one(Refused.Scripted))
      else Right(Housework.Done.Enqueued(Housework.Note.lift.carried(name)))

  def name(turn: Housekeeper.Turn): Housework.Name = turn match
    case Housekeeper.Turn.Waited(name, _)  => name
    case Housekeeper.Turn.Started(name, _) => name
    case Housekeeper.Turn.Failed(name, _)  => name

  def failed(turn: Housekeeper.Turn): Boolean = turn match
    case Housekeeper.Turn.Failed(_, _)                                  => true
    case Housekeeper.Turn.Waited(_, _) | Housekeeper.Turn.Started(_, _) => false

  object Raw extends Newtype[Int, Pure]:
    def hours(value: Int): AutopilotPolicy.Hours = AutopilotPolicy.Hours.lift.carried(carry(value))
