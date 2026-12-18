package com.histmersion
package server

import domain.automation.goals.{GoalRecordService, GoalService, StoredGoal}
import domain.automation.subjects.{Goal, Subject}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Newtype
import util.data.exchange.Bundle

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class GoalRecordContract extends FunSuite:
  import GoalRecordContract.*

  protected def withWorld[A](use: World => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def refused[A](found: Either[Problems, A]): Vector[String] =
    found.fold(_.toVector.map(_.toString), value => fail(s"expected a refusal, got ${value.toString}"))

  private def stored(world: World, slug: Goal.Slug): StoredGoal =
    written(world.goals.snapshot).goals.find(_.goal.slug == slug).getOrElse(fail(s"no goal ${slug.toString}"))

  test("a put creates a goal attributed to the request, and a second put replaces its fields but not its creator"):
    withWorld { world =>
      assertEquals(written(world.records.put(capture, asked)(using rest)), capture)
      val first = stored(world, capture)
      assertEquals(first.goal, Goal(capture, Goal.Title("Capture goal"), Goal.Status.Planned))
      assertEquals(first.mark.creator, rest)
      assertEquals(first.createdAt, Bundle.Time.now(TestComposition.clock))
      assertEquals(first.mark.updated, Bundle.Time.now(TestComposition.clock))
      val replaced = putting(
        title = Goal.Title("Renamed title"),
        status = Goal.Status.Seeding,
        notes = Some(StoredGoal.Notes("progress")),
        tags = Vector(StoredGoal.Tag("bronze-age")),
        start = Some(year(-1200)),
        end = Some(year(-1100))
      )
      assertEquals(written(world.records.put(capture, replaced)(using cli)), capture)
      val second = stored(world, capture)
      assertEquals(second.goal, Goal(capture, Goal.Title("Renamed title"), Goal.Status.Seeding))
      assertEquals(second.notes, Some(StoredGoal.Notes("progress")))
      assertEquals(second.tags, Vector(StoredGoal.Tag("bronze-age")))
      assertEquals(second.period.flatMap(_.start), Some(year(-1200)))
      assertEquals(second.period.flatMap(_.end), Some(year(-1100)))
      assertEquals(second.mark.creator, rest)
      assertEquals(second.mark.uid, first.mark.uid)
    }

  test("a put refuses an inverted period, an unknown parent and a malformed new slug, and writes nothing"):
    withWorld { world =>
      val inverted = refused(world.records.put(bad, putting(start = Some(year(20)), end = Some(year(10))))(using rest))
      assertEquals(inverted, Vector(Period.Problem.EndsBeforeStart(start = year(20), end = year(10)).toString))
      val orphan = refused(world.records.put(bad, putting(parent = Some(Goal.Slug("zq-none"))))(using rest))
      assertEquals(orphan, Vector(GoalRecordService.Refused.Orphaned(Goal.Slug("zq-none")).toString))
      val unnamed = refused(world.records.put(Goal.Slug("Not A Slug"), asked)(using rest))
      assertEquals(unnamed, Vector(GoalRecordService.Refused.Unnamed(Goal.Slug("Not A Slug")).toString))
      assertEquals(written(world.goals.snapshot).goals, Vector.empty)
    }

  test("a sub-goal names its parent, and a patch changes only the fields it names"):
    withWorld { world =>
      val _ = written(world.records.put(capture, putting(start = Some(year(-1200))))(using rest))
      val _ = written(world.records.put(child, putting(parent = Some(capture)))(using rest))
      val parent = stored(world, capture)
      assertEquals(stored(world, child).parentUid, Some(parent.mark.uid))
      val patch = patching(
        notes = Some(StoredGoal.Notes("A deterministic fixture.")),
        end = Some(year(-1000)),
        budget = Some(Money.budget(BigDecimal("2.5")))
      )
      val _ = written(world.records.patch(capture, patch)(using rest))
      val patched = stored(world, capture)
      assertEquals(patched.goal, parent.goal)
      assertEquals(patched.notes, Some(StoredGoal.Notes("A deterministic fixture.")))
      assertEquals(patched.period.flatMap(_.start), Some(year(-1200)))
      assertEquals(patched.period.flatMap(_.end), Some(year(-1000)))
      assertEquals(patched.budgetUsd, Some(Money.budget(BigDecimal("2.5"))))
      val cleared = patching(budget = Some(Money.budget(BigDecimal(0))))
      val _ = written(world.records.patch(capture, cleared)(using rest))
      assertEquals(stored(world, capture).budgetUsd, None)
      val missing = refused(world.records.patch(Goal.Slug("zq-none"), patch)(using rest))
      assertEquals(missing, Vector(GoalRecordService.Refused.Missing(Goal.Slug("zq-none")).toString))
    }

  test("a rename keeps the old slug as an alias every later write follows, and refuses a taken slug"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val _ = written(world.records.put(child, putting(parent = Some(capture)))(using rest))
      val taken = refused(world.records.rename(slug = capture, to = child)(using rest))
      assertEquals(taken, Vector(GoalRecordService.Refused.Taken(child).toString))
      val unnamed = refused(world.records.rename(slug = capture, to = Goal.Slug("Bad Slug"))(using rest))
      assertEquals(unnamed, Vector(GoalRecordService.Refused.Unnamed(Goal.Slug("Bad Slug")).toString))
      assertEquals(
        written(world.records.rename(slug = capture, to = moved)(using rest)),
        GoalRecordService.Renamed(from = capture, to = moved)
      )
      val state = written(world.goals.snapshot)
      assertEquals(GoalService.State.located(state, capture).map(_.goal.slug), Some(moved))
      assertEquals(GoalService.State.parent(state, stored(world, child)), Some(moved))
      assertEquals(
        written(world.records.put(capture, putting(title = Goal.Title("Through the alias")))(using rest)),
        moved
      )
      assertEquals(stored(world, moved).goal.title, Goal.Title("Through the alias"))
      val back = refused(world.records.rename(slug = child, to = capture)(using rest))
      assertEquals(back, Vector(GoalRecordService.Refused.Taken(capture).toString))
    }

  test("a link keeps its note unless a new one is given, and an unlink says whether a link went"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val query = Subject("bronze age collapse")
      val _ =
        written(world.records.link(capture, Goal.Link.Kind.Query, query, Some(StoredGoal.Notes("why")))(using rest))
      val _ = written(world.records.link(capture, Goal.Link.Kind.Query, query, None)(using rest))
      val _ =
        written(world.records.link(capture, Goal.Link.Kind.Source, Subject("zqalpha1990_walls"), None)(using rest))
      assertEquals(
        stored(world, capture).links.map(link => (link.kind, link.ref, link.note)),
        Vector(
          (Goal.Link.Kind.Query, query, Some(StoredGoal.Notes("why"))),
          (Goal.Link.Kind.Source, Subject("zqalpha1990_walls"), None)
        )
      )
      val _ =
        written(world.records.link(capture, Goal.Link.Kind.Query, query, Some(StoredGoal.Notes("new")))(using rest))
      assertEquals(stored(world, capture).links.head.note, Some(StoredGoal.Notes("new")))
      assertEquals(
        written(world.records.unlink(capture, Goal.Link.Kind.Query, query)(using rest)),
        GoalService.Removal.Removed
      )
      assertEquals(
        written(world.records.unlink(capture, Goal.Link.Kind.Query, query)(using rest)),
        GoalService.Removal.Absent
      )
      val missing = refused(world.records.link(Goal.Slug("zq-none"), Goal.Link.Kind.Query, query, None)(using rest))
      assertEquals(missing, Vector(GoalRecordService.Refused.Missing(Goal.Slug("zq-none")).toString))
    }

  test("a delete removes the goal with its links and old slugs and frees its sub-goals"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val _ = written(world.records.put(child, putting(parent = Some(capture)))(using rest))
      val _ = written(world.records.link(capture, Goal.Link.Kind.Query, Subject("a query"), None)(using rest))
      val _ = written(world.records.rename(slug = capture, to = moved)(using rest))
      assertEquals(written(world.records.delete(capture)(using rest)), moved)
      val state = written(world.goals.snapshot)
      assertEquals(state.goals.map(_.goal.slug), Vector(child))
      assertEquals(state.aliases, Vector.empty)
      assertEquals(stored(world, child).parentUid, None)
      val missing = refused(world.records.delete(capture)(using rest))
      assertEquals(missing, Vector(GoalRecordService.Refused.Missing(capture).toString))
    }

object GoalRecordContract:
  final case class World(goals: GoalService, records: GoalRecordService)

  private object Money extends Newtype[BigDecimal, Pure]:
    def budget(raw: BigDecimal): StoredGoal.Budget = StoredGoal.Budget.lift.carried(carry(raw))

  def capture: Goal.Slug = Goal.Slug("zzm9_capture")
  def child: Goal.Slug = Goal.Slug("zzm9_child")
  def moved: Goal.Slug = Goal.Slug("zzm9_moved")
  def bad: Goal.Slug = Goal.Slug("zzm9_bad")

  def rest: Creator = Creator.Unattributed(Creator.Surface.Rest)
  def cli: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  def year(value: Long): Year = Year.fromLong(value).getOrElse(throw AssertionError(s"no year $value"))

  def asked: GoalRecordService.Put = putting()

  def putting(
      title: Goal.Title = Goal.Title("Capture goal"),
      status: Goal.Status = Goal.Status.Planned,
      notes: Option[StoredGoal.Notes] = None,
      tags: Vector[StoredGoal.Tag] = Vector.empty,
      start: Option[Year] = None,
      end: Option[Year] = None,
      parent: Option[Goal.Slug] = None
  ): GoalRecordService.Put =
    GoalRecordService.Put(title, status, notes, tags, Vector.empty, start = start, end = end, parent = parent)

  def patching(
      notes: Option[StoredGoal.Notes] = None,
      end: Option[Year] = None,
      budget: Option[StoredGoal.Budget] = None
  ): GoalRecordService.Patch =
    GoalRecordService.Patch(
      title = None,
      status = None,
      notes = notes,
      tags = None,
      regions = None,
      start = None,
      end = end,
      parent = None,
      budget = budget
    )
