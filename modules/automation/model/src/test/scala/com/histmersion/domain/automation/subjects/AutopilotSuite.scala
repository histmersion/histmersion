package com.histmersion
package domain.automation.subjects

import munit.FunSuite

final class AutopilotSuite extends FunSuite:
  test("the shared ingest cap scales with the backlog within its ceiling, with zero meaning uncapped"):
    assertEquals(
      Autopilot.Count.cap(Autopilot.Count(0), Autopilot.Count(100), Autopilot.Share(0.5), Autopilot.Count(60)),
      Autopilot.Count(0)
    )
    assertEquals(
      Autopilot.Count.cap(Autopilot.Count(20), Autopilot.Count(101), Autopilot.Share(0.5), Autopilot.Count(60)),
      Autopilot.Count(51)
    )
    assertEquals(
      Autopilot.Count.cap(Autopilot.Count(20), Autopilot.Count(101), Autopilot.Share(0.5), Autopilot.Count(40)),
      Autopilot.Count(40)
    )
    assertEquals(
      Autopilot.Count.cap(Autopilot.Count(20), Autopilot.Count(100), Autopilot.Share(0.0), Autopilot.Count(10)),
      Autopilot.Count(20)
    )
