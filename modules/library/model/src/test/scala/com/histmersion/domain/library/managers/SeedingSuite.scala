package com.histmersion
package domain.library.managers

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.managers.Manager
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.UUID

final class SeedingSuite extends FunSuite:
  import SeedingSuite.*

  test("a goal is sourceless while unfinished, linking no source, with an active watcher of its own"):
    val goals = GoalService.State(
      Vector(
        stored("zq-open", Goal.Status.Planned, hour = 1),
        stored("zq-seeding", Goal.Status.Seeding, hour = 2),
        stored("zq-reviewed", Goal.Status.Reviewed, hour = 3),
        stored("zq-done", Goal.Status.Done, hour = 4),
        stored("zq-sourced", Goal.Status.Planned, hour = 5, links = Vector(link(Goal.Link.Kind.Source, "zq_source"))),
        stored("zq-queried", Goal.Status.Planned, hour = 6, links = Vector(link(Goal.Link.Kind.Query, "walls"))),
        stored("zq-paused", Goal.Status.Planned, hour = 7),
        stored("zq-unwatched", Goal.Status.Planned, hour = 8)
      ),
      Vector.empty
    )
    val watchers =
      Vector("zq-open", "zq-seeding", "zq-reviewed", "zq-done", "zq-sourced", "zq-queried").map(slug =>
        watcher(slug, Manager.State.Active)
      ) ++ Vector(
        watcher("zq-paused", Manager.State.Paused),
        manager(
          Manager.Id("seed:zq-unwatched"),
          ManagerKindDefinition.Kind("seed"),
          Goal.Slug("zq-unwatched"),
          Manager.State.Active
        )
      )
    assertEquals(
      Seeding.sourceless(goals, FocusService.State.empty, watchers).map(_.goal),
      Vector(Goal.Slug("zq-open"), Goal.Slug("zq-seeding"), Goal.Slug("zq-queried"))
    )

  test("sourceless goals come in the scheduler's goal order: a pin, a priority, the oldest, the slug"):
    val slugs = Vector("zq-b" -> 1, "zq-a" -> 1, "zq-old" -> 0, "zq-urgent" -> 9, "zq-pinned" -> 9)
    val goals = GoalService.State(slugs.map((slug, hour) => stored(slug, Goal.Status.Planned, hour)), Vector.empty)
    val focus = FocusService.State(
      Vector(
        FocusService.Row.fresh(Goal.Slug("zq-urgent")).modify(_.priority).setTo(GoalFocus.Level(5)),
        FocusService.Row.fresh(Goal.Slug("zq-pinned")).modify(_.pin).setTo(GoalFocus.Pin.Pinned)
      ),
      None
    )
    val watchers = slugs.map((slug, _) => watcher(slug, Manager.State.Active))
    assertEquals(
      Seeding.sourceless(goals, focus, watchers).map(_.goal),
      Vector("zq-pinned", "zq-urgent", "zq-old", "zq-a", "zq-b").map(Words.slug)
    )

  test("a goal's watcher is its watch manager; of two the first by the managers' collation"):
    val goals = GoalService.State(Vector(stored("zq-walls", Goal.Status.Planned, hour = 1)), Vector.empty)
    val found = Seeding.sourceless(
      goals,
      FocusService.State.empty,
      Vector(
        manager(Manager.Id("watch:zq-walls-b"), WatchKind.kind, Goal.Slug("zq-walls"), Manager.State.Active),
        manager(Manager.Id("watch:zq-walls-a"), WatchKind.kind, Goal.Slug("zq-walls"), Manager.State.Active)
      )
    )
    assertEquals(found.map(_.watcher), Vector(Manager.Id("watch:zq-walls-a")))

  test("a goal is due when never swept or swept at least every-hours ago; at most goals-per-tick, in order"):
    val chosen = Seeding.due(
      Vector(
        sourceless("zq-never") -> None,
        sourceless("zq-recent") -> Some(at(Duration.ofHours(-23))),
        sourceless("zq-day") -> Some(at(Duration.ofHours(-24))),
        sourceless("zq-old") -> Some(at(Duration.ofHours(-50))),
        sourceless("zq-late") -> None
      ),
      settings(goals = 3),
      at(Duration.ZERO)
    )
    assertEquals(chosen.map(_.goal), Vector("zq-never", "zq-day", "zq-old").map(Words.slug))

  test("zero goals per tick chooses nothing, however due"):
    assertEquals(
      Seeding.due(Vector(sourceless("zq-never") -> None), settings(goals = 0), at(Duration.ZERO)),
      Vector.empty
    )

  test("the chosen goals are the first goals-per-tick of the due ones, whatever the count"):
    val listed = (1 to 6).toVector.map(n => sourceless(s"zq-$n") -> Option.empty[AutopilotPolicy.At])
    (0 to 8).foreach { n =>
      assertEquals(Seeding.due(listed, settings(goals = n), at(Duration.ZERO)), listed.map(_._1).take(n))
    }

  test("first takes at most the count and reached says when there are enough"):
    assertEquals(Seeding.Count.first(Vector(1, 2, 3), Seeding.Count(2)), Vector(1, 2))
    assertEquals(Seeding.Count.first(Vector(1), Seeding.Count(2)), Vector(1))
    assert(Seeding.Count.reached(Vector(1, 2), Seeding.Count(2)))
    assert(!Seeding.Count.reached(Vector(1), Seeding.Count(2)))
    assert(Seeding.Count.reached(Vector.empty[Int], Seeding.Count(0)))

object SeedingSuite:
  private def now: Instant = Instant.parse("2026-12-27T10:00:00Z")
  private def clockAt(instant: Instant): Clock = Clock.fixed(instant, ZoneOffset.UTC)
  private def at(shift: Duration): AutopilotPolicy.At =
    AutopilotPolicy.At.lift.rewrapped(Manager.Time.at(clockAt(now.plus(shift))))
  private def created(hour: Int): Bundle.Time =
    Bundle.Time.now(clockAt(Instant.parse("2026-12-01T00:00:00Z").plus(Duration.ofHours(hour.toLong))))
  private def mark: Carried.Mark =
    Carried.Mark(Id.of[Record](UUID(0L, 1L)), Id.of[Origin](UUID(1L, 1L)), created(0), Creator.unrecorded)

  object Words extends Newtype[String, Pure]:
    def slug(raw: String): Goal.Slug = Goal.Slug.lift.carried(carry(raw))
    def manager(raw: String): Manager.Id = Manager.Id.lift.carried(carry(raw))
    def subject(raw: String): Subject = Subject.lift.carried(carry(raw))

  object Numbers extends Newtype[Int, Pure]:
    def count(raw: Int): Seeding.Count =
      Seeding.Count.lift.parsed(carry(raw)).fold(refusal => throw IllegalArgumentException(refusal.toString), identity)

  private def link(kind: Goal.Link.Kind, ref: String): StoredGoal.Link =
    StoredGoal.Link(kind, Words.subject(ref), None, created(0))

  private def stored(
      slug: String,
      status: Goal.Status,
      hour: Int,
      links: Vector[StoredGoal.Link] = Vector.empty
  ): StoredGoal =
    StoredGoal(
      Goal(Words.slug(slug), Goal.Title("A goal"), status),
      mark,
      created(hour),
      None,
      Vector.empty,
      Vector.empty,
      None,
      None,
      None,
      None,
      None,
      links,
      Vector.empty
    )

  private def manager(id: Manager.Id, kind: ManagerKindDefinition.Kind, goal: Goal.Slug, state: Manager.State) =
    Manager(
      id,
      kind,
      Some(goal),
      state,
      Manager.PauseRuns(literal = false),
      Manager.Config.empty,
      None,
      None,
      None,
      created = Manager.Time.at(clockAt(now)),
      updated = Manager.Time.at(clockAt(now)),
      Creator.unrecorded
    )

  private def watcher(goal: String, state: Manager.State): Manager =
    manager(Words.manager(s"watch:$goal"), WatchKind.kind, Words.slug(goal), state)

  private def sourceless(goal: String): Seeding.Sourceless =
    Seeding.Sourceless(Words.slug(goal), Words.manager(s"watch:$goal"), GoalFocus.Level.none, created(0))

  private def settings(goals: Int): Seeding.Settings =
    Seeding.Settings(
      goalsPerTick = Numbers.count(goals),
      everyHours = Seeding.Hours(24),
      ingestPerGoal = Seeding.Count(5)
    )
