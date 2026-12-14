package com.histmersion
package domain.library.sources.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source as LibrarySource
import util.data.exchange.{Bundle, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class SourceSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC)
  private def original: Source = Source(
    uid = Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000001")),
    origin = Id.of[Origin](UUID.fromString("00000000-0000-0000-0000-000000000002")),
    citekey = Citekey("zqalpha2000_walls"),
    title = LibrarySource.Title("The walls"),
    authors = Vector(LibrarySource.Author("Alpha, A.")),
    doi = Some(LibrarySource.Doi("10.1000/walls")),
    year = Some(Year(2000)),
    venue = Some(LibrarySource.Venue("Lodz")),
    status = LibrarySource.Status.Unassessed,
    topics = Vector(LibrarySource.Topic("Late Bronze")),
    regions = Vector(LibrarySource.Region("Łódź")),
    tags = Vector(LibrarySource.Tag("Late Bronze")),
    period = Some(Span.from(start = None, end = Some(Year(-100))).toOption.get),
    summary = Some(LibrarySource.Summary("Local summary")),
    notes = None,
    provenance = Some(LibrarySource.Provenance("local")),
    citedByCount = Some(LibrarySource.Count(2)),
    influentialCitations = None,
    addedDate = LibrarySource.Added.of(clock),
    bodySha256 = Some(Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")),
    originalSha256 = None,
    originalExt = None,
    updatedAt = Bundle.Time.now(clock),
    isbns = Vector(LibrarySource.Isbn("9780306406157")),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  )

  test("automatic folding retains local identity and provenance while filling and unioning metadata"):
    val local = original
    val incoming = local
      .modify(_.title)
      .setTo(LibrarySource.Title("The walls of Łódź"))
      .modify(_.venue)
      .setTo(Some(LibrarySource.Venue("Łódź")))
      .modify(_.regions)
      .setTo(Vector(LibrarySource.Region("lodz"), LibrarySource.Region("Rome")))
      .modify(_.tags)
      .setTo(Vector(LibrarySource.Tag("late_bronze")))
      .modify(_.status)
      .setTo(LibrarySource.Status.Current)
      .modify(_.notes)
      .setTo(Some(LibrarySource.Notes("New notes")))
      .modify(_.citedByCount)
      .setTo(Some(LibrarySource.Count(5)))
      .modify(_.creator)
      .setTo(Creator.unrecorded)
    val merged = local.folded(incoming, Citekey("zqmerged2000_walls"), Source.Decisions())
    assertEquals(merged.uid, local.uid)
    assertEquals(merged.origin, local.origin)
    assertEquals(merged.creator, local.creator)
    assertEquals(merged.title, incoming.title)
    assertEquals(merged.venue, incoming.venue)
    assertEquals(merged.tags, local.tags)
    assertEquals(merged.regions, Vector(LibrarySource.Region("Łódź"), LibrarySource.Region("Rome")))
    assertEquals(merged.status, LibrarySource.Status.Current)
    assertEquals(merged.notes, incoming.notes)
    assertEquals(merged.citedByCount, incoming.citedByCount)

  test("explicit decisions choose fields, concatenate prose and hull open historical spans"):
    val local = original
    val incoming = local
      .modify(_.doi)
      .setTo(Some(LibrarySource.Doi("10.1000/other")))
      .modify(_.year)
      .setTo(Some(Year(2001)))
      .modify(_.summary)
      .setTo(Some(LibrarySource.Summary("Bundle summary")))
      .modify(_.period)
      .setTo(Some(Span.from(start = Some(Year(100)), end = None).toOption.get))
      .modify(_.bodySha256)
      .setTo(Some(Bundle.Digest("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")))
    val decisions = Source.Decisions(
      doi = Source.Side.Theirs,
      year = Source.Side.Theirs,
      summary = Source.Prose.Concat,
      period = Source.Period.Hull,
      body = Source.Side.Theirs
    )
    val merged = local.folded(incoming, local.citekey, decisions)
    assertEquals(merged.doi, incoming.doi)
    assertEquals(merged.year, incoming.year)
    assertEquals(merged.summary, Some(LibrarySource.Summary("Local summary\n\nBundle summary")))
    assertEquals(merged.period, Span.from(start = None, end = None).toOption)
    assertEquals(merged.bodySha256, incoming.bodySha256)

  test("an absent local body adopts the incoming body without replacing local identity"):
    val local = original.modify(_.bodySha256).setTo(None)
    val merged = local.folded(original, local.citekey, Source.Decisions())
    assertEquals(merged.bodySha256, original.bodySha256)
    assertEquals(merged.uid, local.uid)

  test("DOI resolver forms and ISBN-10 match their canonical identifiers"):
    val local = original
    val incoming = local
      .modify(_.doi)
      .setTo(Some(LibrarySource.Doi(" HTTPS://DX.DOI.ORG/10.1000/WALLS ")))
      .modify(_.isbns)
      .setTo(Vector(LibrarySource.Isbn("0-306-40615-2")))
    assertEquals(local.strongKeys(incoming), Set(Source.Key.Doi, Source.Key.Isbn))
    assertEquals(LibrarySource.Isbn.isbn13(LibrarySource.Isbn("0-306-40615-3")), None)
    assertEquals(LibrarySource.Isbn.isbn13(LibrarySource.Isbn("9780306406158")), None)

  test("fingerprint candidates are deterministic and blank titles do not match one another"):
    val local = original
    val incoming = local
      .modify(_.title)
      .setTo(LibrarySource.Title("Walls the"))
      .modify(_.doi)
      .setTo(None)
      .modify(_.isbns)
      .setTo(Vector.empty)
    assertEquals(Source.candidates(Vector(local), incoming), Vector(local))
    val blank = local
      .modify(_.title)
      .setTo(LibrarySource.Title(""))
      .modify(_.doi)
      .setTo(None)
      .modify(_.isbns)
      .setTo(Vector.empty)
    assertEquals(Source.candidates(Vector(blank), blank), Vector.empty)
