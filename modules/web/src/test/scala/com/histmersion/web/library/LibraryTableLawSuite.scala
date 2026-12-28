package com.histmersion
package web.library

import api.library.Citekey
import api.library.search.Spot
import api.library.sources.Source
import api.personal.Target
import web.explore.Filter
import web.windows.WindowKey

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class LibraryTableLawSuite extends FunSuite:
  test("the table names the first three authors, then et al."):
    assertEquals(TableRow.authors(Vector("A", " ", "B", "C")), "A, B, C")
    assertEquals(TableRow.authors(Vector("A", "B", "C", "D")), "A, B, C et al.")
    assertEquals(TableRow.authors(Vector.empty), "")

  test("a label word reads with a capital and spaces"):
    assertEquals(TableRow.labelled("bronze_age-collapse"), "Bronze age collapse")
    assertEquals(TableRow.labelled("  "), "")

  test("the range line counts the rows shown, grouped by thousands"):
    val page = ListRange(offset = ListRange.Position.of(50), shown = 50, total = ListRange.Position.of(1464))
    assertEquals(page.line("sources"), "51–100 of 1,464")
    assert(page.hasPrevious)
    val none = ListRange(offset = ListRange.Position.of(0), shown = 0, total = ListRange.Position.of(0))
    assertEquals(none.line("articles"), "No articles")
    assert(!ListRange(offset = ListRange.Position.of(0), shown = 3, total = ListRange.Position.of(3)).hasPrevious)

  test("grouping digits keeps the number and puts a comma every three digits"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.choose(Int.MinValue + 1, Int.MaxValue)) { n =>
        val grouped = ListRange.grouped(n)
        grouped.replace(",", "").toInt == n &&
        grouped.stripPrefix("-").split(',').toVector.drop(1).forall(_.length == 3)
      }
    )
    assert(result.passed, result.status.toString)

  test("a position is never negative"):
    assertEquals(ListRange.Position.number(ListRange.Position.of(-5)), 0)

  test("the Library's sort choices round-trip through their words, relevance being no choice"):
    LibrarySort.values.foreach { sort =>
      val chosen = LibrarySort.chosen(sort.word)
      assertEquals(LibrarySort.of(chosen), sort)
    }
    assertEquals(LibrarySort.chosen(LibrarySort.Relevance.word), None)
    assertEquals(LibrarySort.of(Some(Filter.Order.Cited)), LibrarySort.Relevance)
    assertEquals(LibrarySort.values.map(_.label).toVector, master)

  private def master: Vector[String] =
    Vector("Relevance", "Newest publication", "Oldest publication", "Title", "Period start")

  test("the reading head of a table row says what it is from what the row holds"):
    val head = ReadingHead.of(
      TableRow(
        key = WindowKey.Source(Citekey("smith2001")),
        target = MyLibrary.source(Citekey("smith2001")),
        title = "A title",
        byline = "A, B",
        year = "2001",
        status = Some(Source.Status.Current),
        kind = "",
        period = "",
        page = "/source/smith2001"
      )
    )
    assertEquals(head.what, "2001")
    assertEquals(head.title, "A title")
    assertEquals(head.authors, "A, B")
    assertEquals(head.regions, "")

  test("the ways to add sources are master's three, each with its own address"):
    assertEquals(
      AddSources.ways.map(AddSources.label),
      Vector("Upload a file", "Add by DOI", "Merge another collection")
    )
    assertEquals(AddSources.ways.map(AddSources.path), Vector("/library/upload", "/library/doi", "/library/merge"))

  test("a shelf row's excerpt is the note's first line without its heading marks, cut to the limit"):
    assertEquals(ShelfRow.excerpt("\n## A heading\nmore", limit = 160), "A heading")
    assertEquals(ShelfRow.excerpt("abcdef", limit = 3), "abc…")
    assertEquals(ShelfRow.excerpt("   ", limit = 3), "")
    assertEquals(ShelfRow.day("2026-12-28T02:57:40Z"), "2026-12-28")

  test("only sources and articles can be unread on a shelf"):
    Target.Kind.values.foreach { kind =>
      assertEquals(
        ShelfRow.readable(kind),
        kind == Target.Kind.Source || kind == Target.Kind.Article,
        ShelfRow.kindLabel(kind)
      )
    }

  test("the source kind reads as master's word, none when unknown"):
    assertEquals(ReadingHead.kindWord(Spot.Kind.Paper), "Paper")
    assertEquals(ReadingHead.kindWord(Spot.Kind.Unknown), "")
