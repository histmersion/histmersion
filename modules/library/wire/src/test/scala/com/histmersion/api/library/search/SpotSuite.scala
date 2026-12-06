package com.histmersion.api.library.search

import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.findings.Finding
import com.histmersion.api.library.sources.Source
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class SpotSuite extends FunSuite:
  private def kind(
      doi: Option[Source.Doi] = None,
      venue: Option[Source.Venue] = None,
      provenance: Option[Source.Provenance] = None,
      tags: Vector[Source.Tag] = Vector.empty
  ): Spot.Kind =
    Spot.kindOf(doi = doi, venue = venue, provenance = provenance, tags = tags, topics = Vector.empty)

  private def walls: Spot = Spot(
    citekey = Citekey("zqalpha1990_tell"),
    title = Source.Title("The Walls of Zqtell"),
    claim = Finding.Claim("the walls of Zqtell were raised around 1500 BC"),
    regionName = Some(Finding.Region("Zqtell")),
    lon = Some(Finding.Degrees(34.6)),
    lat = Some(Finding.Degrees(40.0)),
    periodStart = Some(Year(-1520L)),
    periodEnd = Some(Year(-1480L)),
    confidence = Some(Finding.Confidence.High),
    significance = None,
    doi = None,
    sourceKind = Some(Spot.Kind.Unknown)
  )

  private def cove: Spot = Spot(
    citekey = Citekey("zqbeta2001_cove"),
    title = Source.Title("The Harbour at Zqcove"),
    claim = Finding.Claim("Zqcove traded tin with the islands"),
    regionName = None,
    lon = None,
    lat = None,
    periodStart = None,
    periodEnd = None,
    confidence = None,
    significance = None,
    doi = None,
    sourceKind = None
  )

  test("a source's kind: a thesis or a dataset by its words, a book or chapter by an ISBN DOI, else a paper"):
    assertEquals(kind(tags = Vector(Source.Tag("PhD_Thesis"))), Spot.Kind.Thesis)
    assertEquals(kind(venue = Some(Source.Venue("Doctoral Dissertation, Uppsala"))), Spot.Kind.Thesis)
    assertEquals(kind(tags = Vector(Source.Tag("dataset"))), Spot.Kind.Dataset)
    assertEquals(kind(doi = Some(Source.Doi("10.5061/dryad.abc"))), Spot.Kind.Dataset)
    assertEquals(kind(doi = Some(Source.Doi("10.1017/CBO9780511782671"))), Spot.Kind.Book)
    assertEquals(kind(doi = Some(Source.Doi("10.1007/978-3-030-12345-6_7"))), Spot.Kind.Chapter)
    assertEquals(kind(doi = Some(Source.Doi("10.1126/science.aaa1234"))), Spot.Kind.Paper)

  test("a source's kind without a DOI: a book by its provenance, else unknown"):
    assertEquals(kind(provenance = Some(Source.Provenance(" Calibre "))), Spot.Kind.Book)
    assertEquals(kind(provenance = Some(Source.Provenance("archive_org"))), Spot.Kind.Book)
    assertEquals(kind(provenance = Some(Source.Provenance("openalex"))), Spot.Kind.Unknown)
    assertEquals(kind(), Spot.Kind.Unknown)

  test("a page's next offset only while findings remain"):
    assertEquals(
      Spot.Page.of(total = Search.Count(3), hits = Vector(walls, cove), offset = Search.Count(0)).next,
      Some(Search.Count(2))
    )
    assertEquals(Spot.Page.of(total = Search.Count(3), hits = Vector(walls), offset = Search.Count(2)).next, None)
    assertEquals(Spot.Page.of(total = Search.Count(3), hits = Vector.empty, offset = Search.Count(5)).next, None)

  test("geo_when's Markdown: findings under their source, sources by citekey, a footer on a part"):
    assertEquals(
      SearchMarkdown
        .spots(Spot.Page.of(total = Search.Count(2), hits = Vector(cove, walls), offset = Search.Count(0)))
        .shown,
      "### 2 finding(s)\n\n" +
        "- **zqalpha1990_tell** — The Walls of Zqtell\n" +
        "  - the walls of Zqtell were raised around 1500 BC — _Zqtell (40.0, 34.6), 1520 BCE–1480 BCE_\n" +
        "- **zqbeta2001_cove** — The Harbour at Zqcove\n" +
        "  - Zqcove traded tin with the islands — __"
    )
    assertEquals(
      SearchMarkdown.spots(Spot.Page.of(total = Search.Count(7), hits = Vector(walls), offset = Search.Count(1))).shown,
      "### 1 of 7 finding(s)\n\n" +
        "- **zqalpha1990_tell** — The Walls of Zqtell\n" +
        "  - the walls of Zqtell were raised around 1500 BC — _Zqtell (40.0, 34.6), 1520 BCE–1480 BCE_\n\n" +
        "_showing 2–2 of 7 — next: offset=2 — full set: limit=7_"
    )

  test("geo_when's Markdown: nothing found says so, and a page past the end says how many there are"):
    assertEquals(
      SearchMarkdown.spots(Spot.Page.of(total = Search.Count(0), hits = Vector.empty, offset = Search.Count(0))).shown,
      "_No findings match that place/time._"
    )
    assertEquals(
      SearchMarkdown.spots(Spot.Page.of(total = Search.Count(3), hits = Vector.empty, offset = Search.Count(9))).shown,
      "_No findings match that place/time._\n\n_offset=9 is past the end: there are 3_"
    )
