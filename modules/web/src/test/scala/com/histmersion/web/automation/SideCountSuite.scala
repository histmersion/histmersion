package com.histmersion
package web.automation

import api.automation.approvals.Approval

import munit.FunSuite

final class SideCountSuite extends FunSuite:
  test("the side link counts the open decisions, hides none and caps many at 99+"):
    assertEquals(SideCount.badge(Approval.Count(0)), None)
    assertEquals(SideCount.badge(Approval.Count(7)), Some("7"))
    assertEquals(SideCount.badge(Approval.Count(99)), Some("99"))
    assertEquals(SideCount.badge(Approval.Count(250)), Some("99+"))
