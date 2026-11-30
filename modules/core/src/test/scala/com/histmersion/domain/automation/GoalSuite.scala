package com.histmersion
package domain.automation

import com.histmersion.WireEnumValues
import com.histmersion.testsupport.ComparedByValue.given

/** The goal's vocabularies: the link kinds read back what they write, the stages are listed once each. */
class GoalSuite extends munit.FunSuite:

  test("the goal link kinds read back what they write, and no two share a spelling"):
    val w = summon[WireEnumValues[Goal.LinkKind]]
    val wires = w.all.toList.map(w.wire)
    assertEquals(wires.distinct, wires, "two values share a wire spelling")
    w.all.foreach(e => assertEquals(w.fromWire(w.wire(e)), Some(e)))
    assertEquals(w.fromWire(WireEnumValues.Wire("no-such-value")), None)

  test("the goal stages list each value once"):
    assertEquals(Goal.Status.all.distinct, Goal.Status.all)
