package com.histmersion
package domain.automation

import com.histmersion.WireEnumValues
import com.histmersion.testsupport.ComparedByValue.given
import com.histmersion.util.problem.Text.sentence

class GoalSuite extends munit.FunSuite:

  test("the goal link kinds read back what they write, and no two share a spelling"):
    val w = summon[WireEnumValues[Goal.LinkKind]]
    val wires = w.all.toList.map(w.wire)
    assertEquals(wires.distinct, wires, "two values share a wire spelling")
    w.all.foreach(e => assertEquals(w.fromWire(w.wire(e)), Some(e)))
    assertEquals(w.fromWire(WireEnumValues.Wire("no-such-value")), None)

  test("the goal stages list each value once"):
    assertEquals(Goal.Status.all.distinct, Goal.Status.all)

  test("a patch's bound given alone replaces that bound and keeps the other; naming neither keeps both"):
    val slug = Goal.Slug("g")
    val stored = (Some(Year(-1200)), Some(Year(-1000)))
    assertEquals(
      Goal.Patch(periodStart = Some(Year(-1300))).period(slug, stored).toOption,
      Some((Some(-1300), Some(-1000)))
    )
    assertEquals(
      Goal.Patch(periodEnd = Some(Year(-900))).period(slug, stored).toOption,
      Some((Some(-1200), Some(-900)))
    )
    assertEquals(Goal.Patch(title = Some(Goal.Title("t"))).period(slug, stored).toOption, Some(stored))
    assertEquals(Goal.Patch(periodStart = Some(Year(-50))).period(slug, (None, None)).toOption, Some((Some(-50), None)))

  test("a period that starts after it ends is refused, naming the goal and both years"):
    val patched =
      Goal.Patch(periodStart = Some(Year(-900))).period(Goal.Slug("g"), (Some(Year(-1200)), Some(Year(-1000))))
    assertEquals(
      patched.left.map(_.sentence),
      Left("goal 'g': the period would start (900 BCE) after it ends (1000 BCE)")
    )
    val put = Goal.Put(Goal.Title("x"), periodStart = Some(Year(5)), periodEnd = Some(Year(-5))).period(Goal.Slug("p"))
    assertEquals(put.left.map(_.sentence), Left("goal 'p': the period would start (5 CE) after it ends (5 BCE)"))
    assertEquals(
      Goal.Put(Goal.Title("x"), periodStart = Some(Year(-5))).period(Goal.Slug("p")).toOption,
      Some((Some(-5), None))
    )
