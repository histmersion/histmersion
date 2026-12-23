package com.histmersion
package server

import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems

import munit.FunSuite

abstract class FocusServiceContract extends FunSuite:
  protected def withFocus[A](goals: Vector[Goal.Slug])(use: FocusService => A): A

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def recorded(change: FocusService.Change): Boolean = change match
    case FocusService.Change.Recorded(_)  => true
    case FocusService.Change.Unchanged(_) => false

  test("pins and priorities are kept per goal, listed by slug"):
    withFocus(Vector(Goal.Slug("rome"), Goal.Slug("ostia"))) { focus =>
      val _ = ok(focus.pinned(Goal.Slug("rome"), GoalFocus.Pin.Pinned))
      val _ = ok(focus.prioritised(Goal.Slug("ostia"), GoalFocus.Level(4)))
      val _ = ok(focus.prioritised(Goal.Slug("rome"), GoalFocus.Level(-1)))
      val rows = ok(focus.state).rows
      assertEquals(
        rows.map(row => (row.goal, row.pin, row.priority)),
        Vector(
          (Goal.Slug("ostia"), GoalFocus.Pin.Unpinned, GoalFocus.Level(4)),
          (Goal.Slug("rome"), GoalFocus.Pin.Pinned, GoalFocus.Level(-1))
        )
      )
      val _ = ok(focus.pinned(Goal.Slug("rome"), GoalFocus.Pin.Unpinned))
      assertEquals(ok(focus.state).rows.map(_.pin).distinct, Vector(GoalFocus.Pin.Unpinned))
    }

  test("the cap is unset, set, set to none, and set back to the configured default"):
    withFocus(Vector.empty) { focus =>
      assertEquals(ok(focus.state).max, None)
      val _ = ok(focus.capped(Some(GoalFocus.Count(3))))
      assertEquals(ok(focus.state).max, Some(GoalFocus.Count(3)))
      val _ = ok(focus.capped(Some(GoalFocus.Count(0))))
      assertEquals(ok(focus.state).max, Some(GoalFocus.Count(0)))
      val _ = ok(focus.capped(None))
      assertEquals(ok(focus.state).max, None)
    }

  test("a goal joins and leaves the focus once each, with when and why"):
    withFocus(Vector(Goal.Slug("rome"))) { focus =>
      assert(recorded(ok(focus.joined(Goal.Slug("rome"), FocusService.Why("articles to review")))))
      assert(!recorded(ok(focus.joined(Goal.Slug("rome"), FocusService.Why("again")))))
      val joined = ok(focus.state).rows.head
      assertEquals(
        (joined.active, joined.why, joined.since.nonEmpty),
        (GoalFocus.Active.Active, Some(FocusService.Why("articles to review")), true)
      )
      assert(recorded(ok(focus.left(Goal.Slug("rome"), FocusService.Why("reviewed")))))
      assert(!recorded(ok(focus.left(Goal.Slug("rome"), FocusService.Why("again")))))
      val gone = ok(focus.state).rows.head
      assertEquals(
        (gone.active, gone.leftWhy, gone.left.nonEmpty, gone.why),
        (
          GoalFocus.Active.Inactive,
          Some(FocusService.Why("reviewed")),
          true,
          Some(FocusService.Why("articles to review"))
        )
      )
    }
