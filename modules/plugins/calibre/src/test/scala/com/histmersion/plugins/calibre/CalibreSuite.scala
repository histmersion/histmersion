package com.histmersion
package plugins.calibre

import plugin.api.{Plugin, Processes, SourceCollection, SourceFetcher, Text}

import munit.FunSuite

final class CalibreSuite extends FunSuite:
  private def metadata(title: String, author: String): SourceCollection.Metadata = SourceCollection.Metadata(
    Some(SourceFetcher.Work.Title.of(title)),
    Vector(SourceFetcher.Work.Author.of(author)),
    published = None,
    publisher = None,
    description = None,
    tags = Vector.empty,
    identifiers = Map.empty
  )

  test("author cleanup removes editorial roles and life dates while preserving the name Ed"):
    Vector(
      "Güterbock, Hans G." -> "Hans G. Güterbock",
      "Clunies Ross, Margaret (ed.)" -> "Margaret Clunies Ross",
      "Ken Dowden (ed.)" -> "Ken Dowden",
      "Gimbutienė, Marija (1921-1994)" -> "Marija Gimbutienė",
      "Gimbutas, Marija, 1921-1994" -> "Marija Gimbutas",
      "Nilsson, Martin P., b. 1874" -> "Martin P. Nilsson",
      "Dowden, Ken, eds." -> "Ken Dowden",
      "Hans Güterbock, trans." -> "Hans Güterbock",
      "West, M. L. ed." -> "M. L. West",
      "King, Martin Luther, Jr." -> "Martin Luther King Jr.",
      "Smith, Ed" -> "Ed Smith"
    ).foreach { (raw, expected) =>
      assertEquals(
        CalibreMetadata.add(metadata(title = "Atlas", author = raw)).slice(2, 4),
        Vector("--authors", expected)
      )
    }

  test("equal trimmed titles and case-insensitive DOIs produce no metadata write"):
    val current = SourceCollection.Metadata(
      Some(SourceFetcher.Work.Title(" Atlas ")),
      Vector(SourceFetcher.Work.Author("Ada Writer")),
      published = None,
      publisher = None,
      description = None,
      tags = Vector.empty,
      identifiers = Map(SourceCollection.Name("doi") -> SourceCollection.Value("10.0000/ATLAS"))
    )
    val proposed = SourceCollection.Metadata(
      Some(SourceFetcher.Work.Title("  Atlas")),
      Vector(SourceFetcher.Work.Author("Ada Writer")),
      published = None,
      publisher = None,
      description = None,
      tags = Vector.empty,
      identifiers = Map(SourceCollection.Name("doi") -> SourceCollection.Value("10.0000/atlas"))
    )
    assertEquals(CalibreMetadata.changes(current = current, proposed = proposed), Vector.empty)

  test("the metadata guard treats placeholder title and author spellings as blank"):
    Vector("", " ", " Unknown ", "UNKNOWN AUTHOR", "Untitled", "N/A", "?", "none").foreach { blank =>
      assert(CalibreMetadata.valid(metadata(title = blank, author = "Ada Writer")).isLeft)
      assert(CalibreMetadata.valid(metadata(title = "Atlas", author = blank)).isLeft)
    }

  test("numeric ids canonicalize whitespace and zeroes and reject SQL and overflowing text"):
    assertEquals(Calibre.number(SourceCollection.Id(" 001 ")), Right(SourceCollection.Id("1")))
    Vector("1 OR 1=1", "-1", "1000000000", "", "0.5").foreach(text =>
      assert(Calibre.number(SourceCollection.Id.of(text)).isLeft)
    )

  test("machine metadata preserves identifier punctuation, multiple formats and publication details"):
    val text =
      """[{"id":7,"title":"Atlas","authors":"Ada Writer & Bea Reader","pubdate":"2001-02-03","publisher":"Press","comments":"<p>Text</p>","tags":["maps"],"identifiers":{"local":"fixture:7","doi":"10.0000/atlas"},"formats":["Ada/Atlas (7)/atlas.pdf","Ada/Atlas (7)/atlas.epub"],"cover":"Ada/Atlas (7)/cover.jpg"}]"""
    val found = Calibre
      .books(Processes.Ran.Output.of(Text.utf8Bytes(text)), Calibre.Encoding.Machine)
      .fold(problem => fail(problem.toString), identity)
    assertEquals(found.map(_.item.id), Vector(SourceCollection.Id("7")))
    assertEquals(found.head.item.metadata.authors.map(_.plain), Vector("Ada Writer", "Bea Reader"))
    assertEquals(
      found.head.item.metadata.identifiers(SourceCollection.Name("local")),
      SourceCollection.Value("fixture:7")
    )
    assertEquals(found.head.item.metadata.published, Some(SourceCollection.Value("2001-02-03")))
    assertEquals(found.head.item.hasCover, SourceCollection.HasCover(literal = true))

  test("sqlite search quotes apostrophes, sorts all rows by numeric id and stays read-only"):
    val query =
      SourceCollection.Query(Some(SourceCollection.Text("O'Brien' OR 1=1 --")), Some(SourceCollection.Limit(3)))
    val sql = Calibre.sql(query, None, SourceCollection.Limit(3)).plain
    assert(sql.contains("O''Brien'' OR 1=1 --"))
    assert(sql.endsWith("ORDER BY b.id DESC LIMIT 3"))
    assert(!sql.contains("UPDATE "))

  test("malformed and fractional ids are garbled rather than silently discarded"):
    Vector("not json", "{}", "[{\"id\":1.5}]", "[{\"title\":\"No id\"}]").foreach(text =>
      assertEquals(
        Calibre.books(Processes.Ran.Output.of(Text.utf8Bytes(text)), Calibre.Encoding.Machine),
        Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      )
    )
