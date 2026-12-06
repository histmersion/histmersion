package com.histmersion.domain.library.search

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.Citekey
import munit.FunSuite

final class FacetSuite extends FunSuite:
  private val alpha = Citekey("alpha")
  private val beta = Citekey("beta")
  private val gamma = Citekey("gamma")

  test("values that differ in case are one facet, spelled as most sources spell it, ties by the smaller spelling"):
    val values = Vector(
      alpha -> Facet.Value("Troy"),
      beta -> Facet.Value("troy"),
      gamma -> Facet.Value("troy"),
      alpha -> Facet.Value("Hattusa"),
      beta -> Facet.Value("hattusa")
    )
    assertEquals(
      Facet.counted(values, prefix = None, size = Paging.Size(10)),
      Vector(
        Facet.Counted(Facet.Value("troy"), Facet.Count(3)),
        Facet.Counted(Facet.Value("Hattusa"), Facet.Count(2))
      )
    )

  test("a source counts once per facet; empty values are left out; the size keeps the first"):
    val values = Vector(
      alpha -> Facet.Value("b"),
      alpha -> Facet.Value("B"),
      alpha -> Facet.Value(""),
      beta -> Facet.Value("a")
    )
    assertEquals(
      Facet.counted(values, prefix = None, size = Paging.Size(1)),
      Vector(Facet.Counted(Facet.Value("a"), Facet.Count(1)))
    )
    assertEquals(
      Facet.counted(values, prefix = Some(Facet.Prefix("B")), size = Paging.Size(5)),
      Vector(Facet.Counted(Facet.Value("B"), Facet.Count(1)))
    )

  test("a field is named by its word, in any case, around spaces; another word names none"):
    assertEquals(Facet.FieldWord.field(Facet.FieldWord(" Places ")), Some(Facet.Field.Places))
    assertEquals(Facet.FieldWord.field(Facet.FieldWord("provenance")), Some(Facet.Field.Provenance))
    assertEquals(Facet.FieldWord.field(Facet.FieldWord("nonsense")), None)
