package com.histmersion
package domain.automation.focus

import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.subjects.Goal
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids, Origin}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class InMemoryFocusSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC)
  private val person: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))
  private given Creator = person

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  final private class World:
    private val memory = SharedMemory()
    private val goalState = memory.cell(GoalService.State.empty)
    private val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    private val site = Carried.Site(
      clock,
      Ids(clock, Random(41)),
      Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    )
    val goals: GoalService = GoalService.InMemory(goalState, identity, site)
    private val records = GoalRecordService.InMemory(goalState, identity, site)
    val queues: QueueService = QueueService.InMemory(memory.cell(Vector.empty), site)
    val focus: FocusService = FocusService.InMemory(memory.cell(FocusService.State.empty), goals, queues, clock)

    def goal(slug: Goal.Slug): Unit =
      val _ = ok(
        records.put(
          slug,
          GoalRecordService.Put(
            Goal.Title("Walls"),
            Goal.Status.Seeding,
            None,
            Vector.empty,
            Vector.empty,
            start = None,
            end = None,
            None
          )
        )
      )

    def log: Vector[QueueItem] = ok(queues.listed(QueueItem.List.Log))

  test("a pin or a priority on a goal that does not exist is refused and writes nothing"):
    val world = World()
    assertEquals(
      world.focus.pinned(Goal.Slug("zq-typo"), GoalFocus.Pin.Pinned).left.map(_.toVector),
      Left(Vector(GoalService.Refused.Missing))
    )
    assertEquals(
      world.focus.prioritised(Goal.Slug("zq-typo"), GoalFocus.Level(3)).left.map(_.toVector),
      Left(Vector(GoalService.Refused.Missing))
    )
    assertEquals(ok(world.focus.state).rows, Vector.empty)
    assertEquals(world.log, Vector.empty)

  test("each focus change writes one worklog line attributed to whoever made it, the goal linked"):
    val world = World()
    world.goal(Goal.Slug("zq-walls"))
    val _ = ok(world.focus.pinned(Goal.Slug("zq-walls"), GoalFocus.Pin.Pinned))
    val _ = ok(world.focus.prioritised(Goal.Slug("zq-walls"), GoalFocus.Level(2)))
    val _ = ok(world.focus.capped(Some(GoalFocus.Count(4))))
    assertEquals(
      world.log.map(item => (item.text, item.goal, item.mark.creator)),
      Vector(
        (QueueItem.Text("focus: goal zq-walls pinned"), Some(Goal.Slug("zq-walls")), person),
        (QueueItem.Text("focus: goal zq-walls priority 2"), Some(Goal.Slug("zq-walls")), person),
        (QueueItem.Text("focus: at most 4 active goal(s)"), None, person)
      )
    )

  test("a pin and a priority on one goal both survive: neither write replaces the other's column"):
    val world = World()
    world.goal(Goal.Slug("zq-walls"))
    val _ = ok(world.focus.pinned(Goal.Slug("zq-walls"), GoalFocus.Pin.Pinned))
    val _ = ok(world.focus.prioritised(Goal.Slug("zq-walls"), GoalFocus.Level(5)))
    assertEquals(
      ok(world.focus.state).rows.map(row => (row.pin, row.priority)),
      Vector((GoalFocus.Pin.Pinned, GoalFocus.Level(5)))
    )

  test("joining twice records once; leaving a goal never in the focus writes no row and no line"):
    val world = World()
    world.goal(Goal.Slug("zq-walls"))
    assertEquals(
      ok(world.focus.left(Goal.Slug("zq-walls"), FocusService.Why("done"))),
      FocusService.Change.Unchanged(FocusService.Row.fresh(Goal.Slug("zq-walls")))
    )
    assertEquals(ok(world.focus.state).rows, Vector.empty)
    val first = ok(world.focus.joined(Goal.Slug("zq-walls"), FocusService.Why("articles to review")))
    val second = ok(world.focus.joined(Goal.Slug("zq-walls"), FocusService.Why("again")))
    assert(first match
      case FocusService.Change.Recorded(_)  => true
      case FocusService.Change.Unchanged(_) => false)
    assert(second match
      case FocusService.Change.Recorded(_)  => false
      case FocusService.Change.Unchanged(_) => true)
    assertEquals(world.log.map(_.text), Vector(QueueItem.Text("focus: goal zq-walls joined (articles to review)")))
