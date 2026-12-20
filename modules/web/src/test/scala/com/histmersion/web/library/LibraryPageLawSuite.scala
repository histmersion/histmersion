package com.histmersion
package web.library

import api.library.Citekey
import api.research.articles.Slug
import web.explore.Filter
import web.kernel.route.Hashed
import web.windows.{UiState, WindowKey}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class LibraryPageLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val state = for
    shelf <- Gen.oneOf(LibraryPage.Shelf.values.toVector)
    item <- Gen.option(Gen.oneOf(WindowKey.Source(Citekey("a&b:é")), WindowKey.Article(Slug("two words"))))
    order <- Gen.option(Gen.oneOf(Filter.Order.values.toVector))
  yield LibraryPage.State(shelf, item, order)

  test("Library selection, shelf and sort round-trip with the filter and windows"):
    holds(Prop.forAll(state) { selected =>
      val original = UiState.none.catalogued(_ => selected).showing(Vector(WindowKey.About))
      val hashed = summon[Hashed[UiState]]
      val entries = hashed.entries(original)
      val read = hashed.state(Hashed.entries(Hashed.fragment(entries)))
      read == original && hashed.entries(read) == entries
    })

  test("invalid items, shelves and orders are dropped"):
    val hashed = summon[Hashed[LibraryPage.State]]
    assertEquals(hashed.state(Hashed.entries("shelf=no&item=about&librarySort=unknown")), LibraryPage.State.empty)

  test("keyboard navigation stays on the totally ordered page and clamps at each end"):
    holds(Prop.forAll(Gen.nonEmptyListOf(Gen.alphaStr)) { input =>
      val rows = input.toVector.distinct.sorted
      rows.forall { row =>
        LibraryPage.moved(rows, Some(row), LibraryPage.Step.Next).exists(rows.contains) &&
        LibraryPage.moved(rows, Some(row), LibraryPage.Step.Previous).exists(rows.contains)
      } && LibraryPage.moved(rows, rows.lastOption, LibraryPage.Step.Next) == rows.lastOption &&
      LibraryPage.moved(rows, rows.headOption, LibraryPage.Step.Previous) == rows.headOption
    })

  test("an empty page has no keyboard selection"):
    LibraryPage.Step.values.foreach(step => assertEquals(LibraryPage.moved(Vector.empty[String], None, step), None))
