package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.formatting.Format
import com.histmersion.domain.library.checks.Check.{Count, Detail, Item, Rule, Scanned, Suggestions, Text}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.sources.{Body, Source}
import com.histmersion.util.identity.{Origin, Record}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class ShelfSuite extends FunSuite:
  private def unparsed: Format.Parser = new Format.Parser:
    def nodes(text: Format.Text): Vector[Format.Node] = fail("this rule must not parse Markdown")

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  private def source(citekey: Citekey): Source = Source(
    citekey = citekey,
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("A title"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = Source.Status.Current,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = None,
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.of(clock),
    updated = Source.Time.of(clock),
    creator = Creator.Unknown(job = None),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))
  )

  private def citekeys: Vector[Citekey] = Vector(
    Citekey("zqwalls1990_a"),
    Citekey("zqwalls1990_b"),
    Citekey("zqwalls1990_c"),
    Citekey("zqwalls1990"),
    Citekey("zqwal"),
    Citekey("zqwallsx2001_far"),
    Citekey("zz1990_other")
  )

  private def parked(to: Edge.Name): Shelf =
    Shelf(
      sources = citekeys.map(source),
      findings = Vector.empty,
      edges = Vector.empty,
      parked = Vector(
        Edge.Unresolved(
          from = Citekey("zz1990_other"),
          to = to,
          kind = Edge.Kind.Cites,
          creator = Creator.Unknown(job = None)
        )
      ),
      scans = Vector.empty
    )

  test("the closest citekeys: continuations first by length, then shared prefixes, then four letters in common"):
    assertEquals(
      Text.closest(Edge.Name("zqwalls1990"), citekeys, Suggestions(10)),
      Vector(
        Citekey("zqwalls1990_a"),
        Citekey("zqwalls1990_b"),
        Citekey("zqwalls1990_c"),
        Citekey("zqwal"),
        Citekey("zqwallsx2001_far")
      )
    )
    assertEquals(Text.closest(Edge.Name("zqwalls1990"), citekeys, Suggestions(2)).size, 2)
    assertEquals(Text.closest(Edge.Name(" "), citekeys, Suggestions(3)), Vector.empty)
    assertEquals(Text.closest(Edge.Name("zqwalls1990"), citekeys, Suggestions(0)), Vector.empty)

  test("a short target several citekeys continue is ambiguous, the rest beyond the suggestions counted"):
    assertEquals(
      parked(Edge.Name("zqwalls1990x")).found(Rule.UnresolvedShortCitekeys, Suggestions(2), unparsed),
      Vector.empty
    )
    assertEquals(
      parked(Edge.Name("zqwalls1990x")).found(Rule.DanglingEdges, Suggestions(1), unparsed),
      Vector(
        Item(
          Citekey("zz1990_other"),
          Detail.Dangling(
            Edge.Kind.Cites,
            Edge.Name("zqwalls1990x"),
            Check.Form.CitekeyShaped,
            Vector(Citekey("zqwalls1990"))
          )
        )
      )
    )
    assertEquals(
      Shelf(
        sources = citekeys.filterNot(_ == Citekey("zqwalls1990")).map(source),
        findings = Vector.empty,
        edges = Vector.empty,
        parked = parked(Edge.Name("zqwalls1990")).parked,
        scans = Vector.empty
      ).found(Rule.UnresolvedShortCitekeys, Suggestions(2), unparsed),
      Vector(
        Item(
          Citekey("zz1990_other"),
          Detail.Ambiguous(
            Edge.Kind.Cites,
            Edge.Name("zqwalls1990"),
            Vector(Citekey("zqwalls1990_a"), Citekey("zqwalls1990_b")),
            Count(1)
          )
        )
      )
    )

  test("a target that is not citekey-shaped is listed after the citekey-shaped ones"):
    val shelf = Shelf(
      sources = Vector(source(Citekey("zz1990_other"))),
      findings = Vector.empty,
      edges = Vector.empty,
      parked = Vector(Edge.Name("bronze_age"), Edge.Name("zq1999_x")).map(to =>
        Edge
          .Unresolved(from = Citekey("zz1990_other"), to = to, kind = Edge.Kind.Cites, creator = Creator.Unknown(None))
      ),
      scans = Vector.empty
    )
    assertEquals(
      shelf.found(Rule.DanglingEdges, Suggestions(3), unparsed).map(_.detail),
      Vector(
        Detail.Dangling(Edge.Kind.Cites, Edge.Name("zq1999_x"), Check.Form.CitekeyShaped, Vector.empty),
        Detail.Dangling(Edge.Kind.Cites, Edge.Name("bronze_age"), Check.Form.Concept, Vector.empty)
      )
    )

  test("a tag is canonical in lowercase_snake_case, and normalised by lowering and joining with one underscore"):
    assert(Text.canonical(Source.Tag("bronze_age2")))
    assert(!Text.canonical(Source.Tag("_bronze")))
    assert(!Text.canonical(Source.Tag("Bronze age")))
    assertEquals(Text.normalised(Source.Tag(" Bronze -- Age_ ")), Text("bronze_age"))

  test("the year in a citekey is its first four digits; it differs from a stored year written otherwise"):
    assertEquals(Text.yearIn(Citekey("zq19901_x")), Some(Text("1990")))
    assertEquals(Text.yearIn(Citekey("zqx_y")), None)
    assert(Text.differs(Text("1990"), Year(1991L)))
    assert(!Text.differs(Text("1990"), Year(1990L)))

  test("a body's length is counted in characters, and its figure links on a figures/ path"):
    val scan = Body.Text("𐎀 ![a](x/figures/1.png) ![b](assets/2.png) ![](figures/3.png)")
    assertEquals(Text.chars(scan), Count(61))
    assertEquals(Text.figures(scan), Count(2))

  test("the budget takes the stale bodies in order while they fit, and at least the first"):
    def scanned(citekey: Citekey, chars: Count): Scanned =
      Scanned(citekey = citekey, chars = chars, chunks = Count(0), figures = Count(0))
    val stale = Vector(
      scanned(Citekey("zqa_1"), Count(5)),
      scanned(Citekey("zqb_2"), Count(5)),
      scanned(Citekey("zqc_3"), Count(1))
    )
    assertEquals(Shelf.budgeted(stale, Check.Budget(10L)).map(_.citekey), Vector(Citekey("zqa_1"), Citekey("zqb_2")))
    assertEquals(Shelf.budgeted(stale, Check.Budget(1L)).map(_.citekey), Vector(Citekey("zqa_1")))
    assertEquals(Shelf.budgeted(Vector.empty, Check.Budget(1L)), Vector.empty)
