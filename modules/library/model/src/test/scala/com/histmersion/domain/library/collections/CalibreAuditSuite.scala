package com.histmersion
package domain.library.collections

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.collections.Collection.Audit
import domain.library.sources.Source

import munit.FunSuite

final class CalibreAuditSuite extends FunSuite:
  test("volume numbers and Roman numerals keep generated volume citekeys distinct"):
    val first =
      metadata(Collection.Text("A Zq book, Volume I"), Collection.Text("Ivy Zqbook"), Some(Collection.Text("1911")))
    val second =
      metadata(Collection.Text("A Zq book, Vol. 2"), Collection.Text("Ivy Zqbook"), Some(Collection.Text("1911")))
    assertEquals(first.proposed, Some(Citekey("zqbook1911_book_v1")))
    assertEquals(second.proposed, Some(Citekey("zqbook1911_book_v2")))

  private def metadata(
      title: Collection.Text,
      author: Collection.Text,
      published: Option[Collection.Text] = None
  ): Collection.Metadata =
    Collection.Metadata(
      title = Some(title),
      authors = Vector(author),
      published = published,
      publisher = None,
      description = None,
      tags = Vector.empty,
      identifiers = Map.empty
    )

  test("subtitles, punctuation, accents and name order do not make a disagreement"):
    val record = metadata(
      Collection.Text("Perspectives on Hittite Civilization: Selected Writings"),
      Collection.Text("Güterbock, Hans G."),
      Some(Collection.Text("1997"))
    )
    val item = metadata(
      Collection.Text("Perspectives on Hittite Civilization"),
      Collection.Text("Hans G. Guterbock"),
      Some(Collection.Text("1997-01-01"))
    )
    assertEquals(Audit.issues(record = record, item = item), Vector.empty)

  test("bracketed editorial roles and life spans do not become surnames"):
    val record = metadata(Collection.Text("Greek Religion"), Collection.Text("Gimbutienė, Marija (1921-1994)"))
    val item = metadata(Collection.Text("Greek Religion"), Collection.Text("Marija Gimbutiene"))
    assertEquals(Audit.issues(record = record, item = item), Vector.empty)

  test("scraped unknown authors are junk, and Calibre's placeholder year is absent"):
    val record = metadata(Collection.Text("The Hittite Song"), Collection.Text("van Dongen, Erik"))
    val item = metadata(
      Collection.Text("The Hittite Song"),
      Collection.Text("Erik van DongenUnknown"),
      Some(Collection.Text("0101-01-01"))
    )
    assertEquals(Audit.issues(record = record, item = item), Vector(Audit.Issue.Junk))
    assertEquals(item.year, None)

  test("title, author and year disagreements are independent and stable in order"):
    val record =
      metadata(Collection.Text("Greek Religion"), Collection.Text("Burkert, Walter"), Some(Collection.Text("1985")))
    val item = metadata(
      Collection.Text("The Orientalizing Revolution"),
      Collection.Text("Martin West"),
      Some(Collection.Text("1992"))
    )
    assertEquals(
      Audit.issues(record = record, item = item),
      Vector(Audit.Issue.Title, Audit.Issue.Authors, Audit.Issue.Year)
    )

  test("collection metadata proposes the existing acquisition citekey and strips a summary safely"):
    val found = metadata(Collection.Text("A Zq book"), Collection.Text("Ivy Zqbook"), Some(Collection.Text("1911")))
    assertEquals(found.year, Some(Year(1911L)))
    assert(found.proposed.isDefined)
    assertEquals(
      Collection.Text.summary(Collection.Text("<p>A  description.</p>")),
      Some(Source.Summary("A description."))
    )
    assertEquals(Collection.Text.summary(Collection.Text("<p> </p>")), None)
