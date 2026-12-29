package com.histmersion
package server

import api.automation.worklists.{QueueImported, QueueItem as WireItem}
import domain.automation.goals.{GoalRecordService, GoalService, StoredGoal}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueControllers, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Newtype
import util.data.exchange.Bundle

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class GoalServiceContract extends FunSuite:
  import GoalServiceContract.*

  protected def withWorld[A](use: World => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def refused[A](found: Either[Problems, A]): Vector[String] =
    found.fold(_.toVector.map(_.toString), value => fail(s"expected a refusal, got ${value.toString}"))

  private def stored(world: World, slug: Goal.Slug): StoredGoal =
    written(world.goals.snapshot).goals.find(_.goal.slug == slug).getOrElse(fail(s"no goal ${slug.toString}"))

  test("the goals' tally counts them and names the latest change, as the snapshot has them"):
    withWorld { world =>
      assertEquals(written(world.goals.tally), GoalService.Tally.of(Vector.empty))
      assertEquals(written(world.records.put(capture, asked)(using rest)), capture)
      val tally = written(world.goals.tally)
      assertEquals(tally, GoalService.Tally.of(written(world.goals.snapshot).goals))
      assertEquals(tally.goals, GoalService.Tally.Goals(1))
      assertEquals(tally.latest, Some(stored(world, capture).mark.updated))
    }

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

  test("a goal is known by its own slug only: not by an old slug, not after its delete, and agrees with the snapshot"):
    withWorld { world =>
      assertEquals(written(world.goals.known(capture)), false)
      val _ = written(world.records.put(capture, asked)(using rest))
      val _ = written(world.records.put(child, putting(parent = Some(capture)))(using rest))
      assertEquals(written(world.goals.known(capture)), true)
      val _ = written(world.records.rename(slug = capture, to = moved)(using rest))
      val state = written(world.goals.snapshot)
      Vector(capture, moved, child).foreach(slug =>
        assertEquals(written(world.goals.known(slug)), state.goals.exists(_.goal.slug == slug), slug)
      )
      assertEquals(
        Vector(capture, moved, child).map(slug => written(world.goals.known(slug))),
        Vector(false, true, true)
      )
      val _ = written(world.records.delete(moved)(using rest))
      assertEquals(written(world.goals.known(moved)), false)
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

  test("every goal status can be written and patched idempotently without changing its identity"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val first = stored(world, capture)
      Goal.Status.values.foreach { status =>
        val _ = written(world.records.put(capture, putting(status = status))(using cli))
        val patch = patching().modify(_.status).setTo(Some(status))
        val _ = written(world.records.patch(capture, patch)(using cli))
        val once = stored(world, capture)
        val _ = written(world.records.patch(capture, patch)(using cli))
        val twice = stored(world, capture)
        assertEquals(twice, once)
        assertEquals(twice.goal.status, status)
        assertEquals(twice.mark.uid, first.mark.uid)
        assertEquals(twice.mark.creator, first.mark.creator)
        assertEquals(twice.createdAt, first.createdAt)
      }
    }

  test("renaming through an alias composes, can return to an owned alias and never leaves a live slug as an alias"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val first = stored(world, capture)
      val _ = written(world.records.rename(slug = capture, to = moved)(using rest))
      val _ = written(world.records.rename(slug = capture, to = child)(using rest))
      Vector(capture, moved, child).foreach(slug => assertEquals(written(world.goals.canonical(slug)), child))
      val _ = written(world.records.rename(slug = moved, to = capture)(using rest))
      val state = written(world.goals.snapshot)
      assertEquals(state.goals.map(_.mark.uid), Vector(first.mark.uid))
      assertEquals(state.aliases.map(_.alias).toSet, Set(moved, child))
      assert(!state.aliases.exists(alias => state.goals.exists(_.goal.slug == alias.alias)))
      Vector(capture, moved, child).foreach(slug => assertEquals(written(world.goals.canonical(slug)), capture))
    }

  test("parent cycles survive reads and renames without recursive alias or parent lookup"):
    withWorld { world =>
      val _ = written(world.records.put(capture, asked)(using rest))
      val _ = written(world.records.put(child, putting(parent = Some(capture)))(using rest))
      val cycle = patching().modify(_.parent).setTo(Some(child))
      val _ = written(world.records.patch(capture, cycle)(using rest))
      val _ = written(world.records.rename(slug = capture, to = moved)(using rest))
      val state = written(world.goals.snapshot)
      val parent = stored(world, moved)
      val kid = stored(world, child)
      assertEquals(GoalService.State.parent(state, parent), Some(child))
      assertEquals(GoalService.State.parent(state, kid), Some(moved))
      assertEquals(GoalService.State.children(state, parent).map(_.goal.slug), Vector(child))
      assertEquals(GoalService.State.children(state, kid).map(_.goal.slug), Vector(moved))
    }

  test("a refused period patch preserves all fields and each retained bound is checked"):
    withWorld { world =>
      val _ =
        written(world.records.put(capture, putting(start = Some(year(-1200)), end = Some(year(-1000))))(using rest))
      val before = stored(world, capture)
      val invalid = patching(end = Some(year(-1300))).modify(_.title).setTo(Some(Goal.Title("Refused")))
      assert(world.records.patch(capture, invalid)(using rest).isLeft)
      assertEquals(stored(world, capture), before)
      val _ = written(world.records.patch(capture, patching(end = Some(year(-1200))))(using rest))
      val equal = stored(world, capture)
      assertEquals(equal.period.flatMap(_.start), Some(year(-1200)))
      assertEquals(equal.period.flatMap(_.end), Some(year(-1200)))
    }

  test("worklist goal reads select exact item refs, resolve owned aliases and order tied titles by slug in byte order"):
    withWorld { world =>
      val specs = Vector(
        Goal.Slug("zzm9_z") -> Goal.Title("\uD800\uDC00"),
        Goal.Slug("zzm9_b") -> Goal.Title("\uE000"),
        Goal.Slug("zzm9_a") -> Goal.Title("\uE000")
      )
      specs.foreach { (slug, title) =>
        val _ = written(world.records.put(slug, putting(title = title))(using rest))
        val _ = written(world.records.link(slug, Goal.Link.Kind.QueueItem, Subject("7"), None)(using rest))
      }
      val _ = written(world.records.put(capture, asked)(using rest))
      val _ = written(world.records.link(capture, Goal.Link.Kind.QueueItem, Subject("07"), None)(using rest))
      val _ = written(world.records.rename(slug = capture, to = moved)(using rest))
      val state = written(world.goals.snapshot)
      val expected = GoalService.Worklist.of(state, Vector(QueueItem.Text("7")), Vector(capture))
      val mark = stored(world, moved).mark
      val item = QueueItem
        .added(
          QueueItem.Id(7),
          mark,
          QueueServiceContract
            .adding(QueueItem.List.Tasks, QueueItem.Text("fixture"))
            .modify(_.goal)
            .setTo(Some(capture)),
          TestComposition.clock
        )
        .fold(problems => fail(problems.toString), identity)
      val found = written(world.goals.worklist(Vector(item)))
      assertEquals(found, expected)
      assertEquals(found.links.map(_.goal.slug), Vector(Goal.Slug("zzm9_a"), Goal.Slug("zzm9_b"), Goal.Slug("zzm9_z")))
      assertEquals(found.labels, Vector(GoalService.Label(capture, Goal.Title("Capture goal"))))
      assertEquals(written(world.goals.queueLinks(capture)), Vector(QueueItem.Text("07")))
      assertEquals(written(world.goals.worklist(Vector.empty)), GoalService.Worklist(Vector.empty, Vector.empty))
    }

  test("the queue listing keeps an item's own goal first and deduplicates linked goals in title order"):
    withWorld { world =>
      val _ = written(world.records.put(capture, putting(title = Goal.Title("Own")))(using rest))
      val _ = written(world.records.put(child, putting(title = Goal.Title("Alpha")))(using rest))
      val _ = written(world.records.put(moved, putting(title = Goal.Title("Beta")))(using rest))
      val item = written(
        world.queues.addition(
          QueueServiceContract
            .adding(QueueItem.List.Tasks, QueueItem.Text("fixture"))
            .modify(_.goal)
            .setTo(Some(capture))
        )(using rest)
      )
      Vector(moved, capture, child).foreach(slug =>
        val _ = written(
          world.records.link(slug, Goal.Link.Kind.QueueItem, Subject.lift.carried(QueueItem.Id.written(item.id)), None)(
            using rest
          )
        )
      )
      val controllers = QueueControllers(
        world.queues,
        world.goals,
        QueueControllers.Acquisitions.none,
        QueueControllers.Pages(size = Paging.Size(500), most = Paging.Size(500))
      )
      val listing = written(controllers.list(QueueImported.List("tasks"), None, None, None, None, None))
      assertEquals(
        listing.goals,
        Vector(
          WireItem.ItemGoals(
            WireItem.Id.lift.carried(item.id),
            Vector(
              WireItem.GoalRef(WireItem.Goal.lift.carried(capture), WireItem.Title("Own")),
              WireItem.GoalRef(WireItem.Goal.lift.carried(child), WireItem.Title("Alpha")),
              WireItem.GoalRef(WireItem.Goal.lift.carried(moved), WireItem.Title("Beta"))
            )
          )
        )
      )
      assertEquals(
        written(
          controllers.list(
            QueueImported.List("tasks"),
            None,
            Some(WireItem.Goal.lift.carried(child)),
            None,
            None,
            None
          )
        ).items.map(_.id),
        Vector(WireItem.Id.lift.carried(item.id))
      )
    }

object GoalServiceContract:
  final case class World(goals: GoalService, records: GoalRecordService, queues: QueueService)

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
