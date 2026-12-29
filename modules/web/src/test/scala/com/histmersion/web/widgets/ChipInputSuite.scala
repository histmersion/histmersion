package com.histmersion
package web.widgets

import api.library.search.Facet

import munit.FunSuite

final class ChipInputSuite extends FunSuite:
  private val cline = Facet(Facet.Value("Cline"), Facet.Count(4), None, Facet.Contested.settled)
  private val knapp = Facet(Facet.Value("Knapp"), Facet.Count(2), None, Facet.Contested.settled)
  private val knappAgain = Facet(Facet.Value("Knapp"), Facet.Count(1), None, Facet.Contested.settled)

  test("a typed entry is trimmed and kept once; blank text adds nothing"):
    assertEquals(ChipInput.Entry.typed("  Cline  "), Some(ChipInput.Entry("Cline")))
    assertEquals(ChipInput.Entry.typed("   "), None)
    val held = Vector(ChipInput.Entry("Cline"))
    assertEquals(ChipInput.added(held, ChipInput.Entry("Cline")), held)
    assertEquals(ChipInput.added(held, ChipInput.Entry("Knapp")), held :+ ChipInput.Entry("Knapp"))

  test("the suggestions leave out what is already chosen, each once"):
    val offered = ChipInput.offered(
      Vector(cline, knapp, knappAgain),
      Vector(ChipInput.Entry("Cline"))
    )
    assertEquals(offered, Vector(ChipInput.Entry("Knapp")))
    assertEquals(ChipInput.prefix("  kn "), Some(Facet.Prefix("kn")))
    assertEquals(ChipInput.prefix("  "), None)

  test("the highlight walks the suggestions round, and none is highlighted when there are none"):
    assertEquals(ChipInput.moved(None, 3, forward = true), Some(0))
    assertEquals(ChipInput.moved(Some(2), 3, forward = true), Some(0))
    assertEquals(ChipInput.moved(None, 3, forward = false), Some(2))
    assertEquals(ChipInput.moved(Some(0), 3, forward = false), Some(2))
    assertEquals(ChipInput.moved(Some(1), 0, forward = true), None)
