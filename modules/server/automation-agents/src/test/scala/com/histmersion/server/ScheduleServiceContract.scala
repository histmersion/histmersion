package com.histmersion
package server

import domain.automation.managers.{Cron, Manager, ManagerService, Schedules, ScheduleService}
import domain.automation.subjects.Goal
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Duration, Instant}

abstract class ScheduleServiceContract extends FunSuite:
  import ScheduleServiceContract.*

  protected def withSchedules[A](legacy: Vector[Schedules.Legacy])(use: World => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("legacy schedules become one paused watcher per goal, with the most frequent cron, once"):
    withSchedules(
      Vector(acquisition(Goal.Slug("hittites")), currency(Goal.Slug("hittites")), currency(Goal.Slug("luwians")))
    ) { world =>
      val converted = ok(world.schedules.converted)
      assertEquals(converted.map(_.goal), Vector(Goal.Slug("hittites"), Goal.Slug("luwians")))
      assertEquals(converted.map(_.created).distinct, Vector(ScheduleService.Watcher.New))
      val watcher = ok(world.managers.found(Manager.Id("watch:hittites")))
      assertEquals(watcher.state, Manager.State.Paused)
      assertEquals(watcher.cron, Some(Cron.Text("0 3 * * *")))
      assertEquals(watcher.nextTick, Some(next))
      assertEquals(
        watcher.config.sweeps,
        Some(Vector(Manager.Config.Sweep("acquisition"), Manager.Config.Sweep("currency")))
      )
      assertEquals(watcher.config.budgetUsd, Some(Manager.Config.Usd(2.5)))
      assertEquals(ok(world.managers.items(watcher.id, Set.empty)), Vector.empty)
      assert(
        ok(world.managers.events(watcher.id, None, Manager.Event.Limit(10))).exists(
          _.kind == Manager.Event.Kind.Migrated
        )
      )
      assertEquals(ok(world.schedules.converted), Vector.empty)
      assertEquals(ok(world.schedules.listed(None)).map(_.source).distinct, Vector(Schedules.Source.Watcher))
    }

  test("an existing watcher keeps its own cron and settings and gains the enabled schedules' sweeps"):
    withSchedules(Vector(acquisition(Goal.Slug("hittites")))) { world =>
      val _ = ok(
        world.managers.create(
          ManagerService.Created(
            Manager.Id("watch:hittites"),
            Schedules.kind,
            Some(Goal.Slug("hittites")),
            Manager.State.Active,
            Manager.PauseRuns(literal = false),
            Manager.Config.empty.modify(_.sweeps).setTo(Some(Vector(Manager.Config.Sweep("currency")))),
            Some(Cron.Text("@weekly")),
            None
          )
        )
      )
      val converted = ok(world.schedules.converted)
      assertEquals(converted.map(_.created), Vector(ScheduleService.Watcher.Existing))
      val watcher = ok(world.managers.found(Manager.Id("watch:hittites")))
      assertEquals(watcher.state, Manager.State.Active)
      assertEquals(watcher.cron, Some(Cron.Text("@weekly")))
      assertEquals(
        watcher.config.sweeps,
        Some(Vector(Manager.Config.Sweep("acquisition"), Manager.Config.Sweep("currency")))
      )
    }

  test("two converters running at once convert each goal once"):
    withSchedules(Vector(acquisition(Goal.Slug("hittites")), currency(Goal.Slug("luwians")))) { world =>
      val answers = Scope.supervised {
        Vector.fill(2)(Scope.fork(world.schedules.converted)).map(_.join())
      }
      val done = answers.flatMap(ok)
      assertEquals(done.map(_.goal).sorted, Vector(Goal.Slug("hittites"), Goal.Slug("luwians")))
      assertEquals(
        ok(world.managers.events(Manager.Id("watch:hittites"), None, Manager.Event.Limit(10)))
          .count(_.kind == Manager.Event.Kind.Migrated),
        1
      )
    }

  test("setting a schedule creates the paused watcher, a second sweep shares its cron, turning one off cancels it"):
    withSchedules(Vector.empty) { world =>
      val set = ok(world.schedules.set(asked(Schedules.Sweep.Acquisition, Cron.Text("0 4 * * *"), on = true)))
      assertEquals(set.source, Schedules.Source.Watcher)
      val watcher = ok(world.managers.found(Manager.Id("watch:hittites")))
      assertEquals(watcher.state, Manager.State.Paused)
      assertEquals(watcher.config.sweeps, Some(Vector(Manager.Config.Sweep("acquisition"))))
      val _ = ok(world.schedules.set(asked(Schedules.Sweep.Currency, Cron.Text("0 4 * * *"), on = true)))
      assertEquals(
        ok(world.schedules.listed(Some(Goal.Slug("hittites")))).map(_.sweep),
        Vector(Schedules.Sweep.Acquisition, Schedules.Sweep.Currency)
      )
      val pending = ok(
        world.managers.add(
          Manager.Item.Added(
            Manager.Item.Key(watcher.id, Schedules.Sweep.Currency.item, Manager.Item.Target("hittites")),
            Manager.Item.Priority.none,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Cron
          )
        )
      )
      val _ = ok(world.schedules.set(asked(Schedules.Sweep.Currency, Cron.Text("0 4 * * *"), on = false)))
      assertEquals(ok(world.managers.item(pending.id)).status, Manager.Item.Status.Cancelled)
      assertEquals(
        ok(world.managers.found(watcher.id)).config.sweeps,
        Some(Vector(Manager.Config.Sweep("acquisition")))
      )
    }

  test("a cron more frequent than the least interval is refused and writes nothing"):
    withSchedules(Vector.empty) { world =>
      assert(world.schedules.set(asked(Schedules.Sweep.Acquisition, Cron.Text("* * * * *"), on = true)).isLeft)
      assertEquals(ok(world.managers.listed), Vector.empty)
    }

  test("removing a schedule takes the sweep out of the watcher and keeps the watcher; a second removal keeps"):
    withSchedules(Vector.empty) { world =>
      val _ = ok(world.schedules.set(asked(Schedules.Sweep.Acquisition, Cron.Text("0 4 * * *"), on = true)))
      assertEquals(
        ok(world.schedules.removed(Goal.Slug("hittites"), Schedules.Sweep.Acquisition)),
        ScheduleService.Removal.Removed
      )
      assertEquals(ok(world.managers.found(Manager.Id("watch:hittites"))).config.sweeps, Some(Vector.empty))
      assertEquals(
        ok(world.schedules.removed(Goal.Slug("hittites"), Schedules.Sweep.Acquisition)),
        ScheduleService.Removal.Kept
      )
    }

  test("an unconverted legacy row is listed as such, and setting its schedule replaces it"):
    withSchedules(Vector(acquisition(Goal.Slug("hittites")))) { world =>
      assertEquals(ok(world.schedules.listed(None)).map(_.source), Vector(Schedules.Source.Legacy))
      val _ = ok(world.schedules.set(asked(Schedules.Sweep.Acquisition, Cron.Text("0 4 * * *"), on = true)))
      assertEquals(ok(world.schedules.listed(None)).map(_.source), Vector(Schedules.Source.Watcher))
      assertEquals(ok(world.schedules.converted), Vector.empty)
    }

object ScheduleServiceContract:
  final case class World(managers: ManagerService, schedules: ScheduleService)

  def next: Cron.Time = Stamp.at

  private object Stamp extends Newtype[Instant, Pure]:
    def at: Cron.Time = Cron.Time.lift.carried(carry(Instant.parse("2026-12-24T03:00:00Z")))

  def acquisition(goal: Goal.Slug): Schedules.Legacy = Schedules.Legacy(
    goal,
    Schedules.Sweep.Acquisition,
    Cron.Text("0 3 * * *"),
    Manager.Config.Flag(literal = true),
    Some(Manager.Config.Usd(2.5)),
    Some(next)
  )

  def currency(goal: Goal.Slug): Schedules.Legacy = Schedules.Legacy(
    goal,
    Schedules.Sweep.Currency,
    Cron.Text("@weekly"),
    Manager.Config.Flag(literal = true),
    Some(Manager.Config.Usd(1.0)),
    None
  )

  def asked(sweep: Schedules.Sweep, cron: Cron.Text, on: Boolean): ScheduleService.Asked = ScheduleService.Asked(
    goal = Goal.Slug("hittites"),
    sweep = sweep,
    cron = cron,
    enabled = if on then Manager.Config.Flag(literal = true) else Manager.Config.Flag(literal = false),
    budget = None,
    least = Duration.ofMinutes(60)
  )
