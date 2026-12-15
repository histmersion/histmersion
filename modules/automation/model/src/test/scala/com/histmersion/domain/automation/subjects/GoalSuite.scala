package com.histmersion
package domain.automation.subjects

import munit.FunSuite

final class GoalSuite extends FunSuite:
  test("a stated goal trims its boundary, keeps case and ignores a blank filter"):
    assertEquals(Goal.Slug.stated(Goal.Slug("  Focus-goal  ")), Some(Goal.Slug("Focus-goal")))
    assertEquals(Goal.Slug.stated(Goal.Slug("Focus-goal")), Some(Goal.Slug("Focus-goal")))
    assertEquals(Goal.Slug.stated(Goal.Slug(" \t\n")), None)
