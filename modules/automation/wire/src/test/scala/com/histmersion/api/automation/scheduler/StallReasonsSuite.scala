package com.histmersion
package api.automation.scheduler

import api.automation.goals.Goal as WireGoal
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class StallReasonsSuite extends FunSuite:
  private def stall(goal: WireGoal.Slug, code: SchedulerInfo.Code): SchedulerInfo.Stall =
    SchedulerInfo.Stall(goal, SchedulerInfo.Days(9), code, SchedulerInfo.Text("why"), SchedulerInfo.Action("act"))

  private def stalls: Vector[SchedulerInfo.Stall] = Vector(
    stall(WireGoal.Slug("zq-a"), SchedulerInfo.Code("no-model")),
    stall(WireGoal.Slug("zq-b"), SchedulerInfo.Code("plan-waits")),
    stall(WireGoal.Slug("zq-c"), SchedulerInfo.Code("no-model")),
    stall(WireGoal.Slug("zq-d"), SchedulerInfo.Code("failed"))
  )

  test("stalls are counted once per reason, the counts adding up to the stalls, most frequent first"):
    val counted = SchedulerInfo.Stalls.counted(stalls)
    assertEquals(
      counted.map(found => (found.code.shown, found.count.shown)),
      Vector(("no-model", "2"), ("failed", "1"), ("plan-waits", "1"))
    )
    assertEquals(counted.map(_.count.shown.toInt).sum, stalls.size)
    assertEquals(SchedulerInfo.Stalls.counted(stalls.reverse), counted)
    assertEquals(SchedulerInfo.Stalls.counted(Vector.empty), Vector.empty)

  test("the Markdown opens with the count by reason"):
    val answer = SchedulerInfo.Stalls(
      SchedulerInfo.Days(7),
      SchedulerInfo.Text("now"),
      stalls,
      SchedulerInfo.Stalls.counted(stalls)
    )
    assert(
      SchedulerInfo.Stalls.markdown(answer).shown.startsWith("4 stalled: no-model 2 · failed 1 · plan-waits 1"),
      SchedulerInfo.Stalls.markdown(answer).shown
    )
