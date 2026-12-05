package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.util.identity.{Origin, Record}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class PutSuite extends FunSuite:
  private def clock(text: String): Clock = Clock.fixed(Instant.parse(text), ZoneOffset.UTC)

  private def made: Put.Made = Put.Made(
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L)),
    creator = Creator.Manual(Creator.Part.Unrecorded),
    added = Source.Added.of(clock("2026-12-05T10:00:00Z")),
    at = Source.Time.of(clock("2026-12-05T10:00:00Z"))
  )

  private def bare: Put = Put(
    title = Source.Title("The walls of Zqtell"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty
  )

  test("a new source is unassessed, stamped with what made it"):
    val fresh = bare.fresh(Citekey("zqalpha1990_tell"), made)
    assertEquals(fresh.status, Source.Status.Unassessed)
    assertEquals(fresh.uid, made.uid)
    assertEquals(fresh.origin, made.origin)
    assertEquals(fresh.added, made.added)
    assertEquals(fresh.updated, made.at)
    assertEquals(fresh.creator, made.creator)

  test("a put over a source replaces every field it carries, absent ones included, and keeps who made it"):
    val first = Put(
      title = Source.Title("Walls"),
      authors = Vector(Source.Author("Zqauthor, Ann")),
      doi = Some(Source.Doi("10.1/zq")),
      year = Some(Year(1990L)),
      venue = Some(Source.Venue("Zq Studies")),
      status = Some(Source.Status.Current),
      topics = Vector(Source.Topic("walls")),
      regions = Vector(Source.Region("Zqland")),
      tags = Vector(Source.Tag("bronze")),
      period = None,
      summary = Some(Source.Summary("A tell.")),
      body = None,
      notes = Some(Source.Notes("Notes.")),
      citedBy = Some(Source.Count(3)),
      influential = Some(Source.Count(1)),
      provenance = Some(Source.Provenance("oa")),
      calibre = Some(Source.CalibreId("7")),
      findings = Vector.empty
    ).fresh(Citekey("zqalpha1990_tell"), made)
    val later = Source.Time.of(clock("2026-12-06T10:00:00Z"))
    val again = bare.over(first, later)
    assertEquals(again.title, bare.title)
    assertEquals(again.authors, Vector.empty)
    assertEquals(again.doi, None)
    assertEquals(again.calibre, None)
    assertEquals(again.status, Source.Status.Unassessed)
    assertEquals(again.updated, later)
    assertEquals(again.uid, first.uid)
    assertEquals(again.added, first.added)
    assertEquals(again.creator, first.creator)

  test("a blank DOI or venue is stored as none"):
    val blank = Put(
      title = Source.Title("Walls"),
      authors = Vector.empty,
      doi = Some(Source.Doi(" ")),
      year = None,
      venue = Some(Source.Venue("")),
      status = None,
      topics = Vector.empty,
      regions = Vector.empty,
      tags = Vector.empty,
      period = None,
      summary = None,
      body = None,
      notes = None,
      citedBy = None,
      influential = None,
      provenance = None,
      calibre = None,
      findings = Vector.empty
    ).fresh(Citekey("zqalpha1990_tell"), made)
    assertEquals(blank.doi, None)
    assertEquals(blank.venue, None)
