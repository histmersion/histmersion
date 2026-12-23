package com.histmersion
package web.explore

import api.library.search.Facet

import munit.FunSuite

final class SuggestionsSuite extends FunSuite:
  private def facet(text: String): Facet =
    Facet(
      value = Filter.present[Facet.Value](text).getOrElse(Facet.Value("?")),
      count = Facet.Count(1),
      id = None,
      contested = Facet.Contested.settled
    )

  private val tags = Suggestions.Scope(Filter.Chip.Field.Tags, Filter.none.asked(limit = None, offset = None))
  private val places = Suggestions.Scope(Filter.Chip.Field.Places, Filter.none.asked(limit = None, offset = None))
  private val answered = Suggestions.none.answered(tags, Facet.Prefix("sa"), Vector(facet("Samos"), facet("Sardis")))

  test("a prefix answered once is known and offered as answered"):
    assert(answered.known(tags, Facet.Prefix("sa")))
    assertEquals(
      answered.offered(tags, Facet.Prefix("sa")).map(_.value),
      Vector(Facet.Value("Samos"), Facet.Value("Sardis"))
    )

  test("a longer prefix is offered at once from the shorter answer, before the server answers it"):
    assert(!answered.known(tags, Facet.Prefix("sar")))
    assertEquals(answered.offered(tags, Facet.Prefix("SAR")).map(_.value), Vector(Facet.Value("Sardis")))

  test("another field or filter starts afresh"):
    assertEquals(answered.offered(places, Facet.Prefix("sa")), Vector.empty)
    assert(!answered.within(places).known(tags, Facet.Prefix("sa")))
    assertEquals(answered.within(tags), answered)

  test("a prefix with no shorter answer offers nothing yet"):
    assertEquals(answered.offered(tags, Facet.Prefix("k")), Vector.empty)
