package com.histmersion
package api

import java.util.Locale

import com.histmersion.api.exchange.MergeJobState
import com.histmersion.api.library.{Confidence, NeighborTarget}

class WireSpellingLocaleSuite extends munit.FunSuite:

  private val turkish = Locale.forLanguageTag("tr-TR")

  private def spellings[E](using w: WireEnumValues[E]): List[WireEnumValues.Wire] = w.all.toList.map(w.wire)

  private def readsBack[E](using w: WireEnumValues[E]): Boolean = w.all.forall(e => w.fromWire(w.wire(e)).contains(e))

  test("an enum's name spelling is the locale-free lowering, never the Turkish one (capital I stays i)"):
    val name = MergeJobState.Interrupted.toString
    assertNotEquals(name.toLowerCase(turkish), name.toLowerCase(Locale.ROOT), "a name that tells the two apart")
    assertEquals(name.toLowerCase(Locale.ROOT), "interrupted")
    assertEquals(WireEnumValues.Wire.ofName(MergeJobState.Interrupted), WireEnumValues.Wire("interrupted"))

  test("Confidence is spelled with the locale-free lowering of its names and reads its spellings back"):
    val expected = List(
      WireEnumValues.Wire("high"),
      WireEnumValues.Wire("medium"),
      WireEnumValues.Wire("low"),
      WireEnumValues.Wire("contested")
    )
    assertEquals(spellings[Confidence], expected)
    assert(readsBack[Confidence])

  test("NeighborTarget is spelled with the locale-free lowering of its names and reads its spellings back"):
    val expected =
      List(WireEnumValues.Wire("source"), WireEnumValues.Wire("article"), WireEnumValues.Wire("unresolved"))
    assertEquals(spellings[NeighborTarget], expected)
    assert(readsBack[NeighborTarget])
