package com.histmersion.util.jobs.verified

import com.histmersion.util.jobs.verified.Stage.*
import munit.FunSuite

final class StageLawSuite extends FunSuite:
  private val stages: Vector[Stage] = Vector(Queued, Running, Paused, Done, Failed, Cancelled)

  private val currentApp = Set[(Stage, Stage)](
    Queued -> Running,
    Queued -> Failed,
    Running -> Done,
    Running -> Failed,
    Running -> Paused,
    Paused -> Running,
    Running -> Cancelled,
    Paused -> Cancelled,
    Queued -> Cancelled
  )

  test("the table allows exactly the current app's transitions (api.jobs.JobState.next)"):
    val allowed = for
      from <- stages
      to <- stages
      if allows(from = from, to = to)
    yield (from, to)
    assertEquals(allowed.toSet[(Stage, Stage)], currentApp)

  test("a transition answers its target exactly when the table allows it"):
    for
      from <- stages
      to <- stages
    do assertEquals(transition(from = from, to = to).isDefined, allows(from = from, to = to))

  test("a compare-and-set moves only from the expected stage"):
    for
      current <- stages
      expected <- stages
      to <- stages
    do
      val moved = swapped(current = current, expected = expected, to = to)
      assertEquals(moved.isDefined, same(one = current, other = expected) && allows(from = expected, to = to))
      assertEquals(swaps(current = current, expected = expected, to = to), moved.isDefined)

  test("terminal stages have no exit and every stage is reached from Queued"):
    for
      from <- stages
      to <- stages
    do assert(terminalHasNoExit(from = from, to = to))
    stages.foreach(stage => assert(same(one = pathFromQueued(stage).last, other = stage)))
