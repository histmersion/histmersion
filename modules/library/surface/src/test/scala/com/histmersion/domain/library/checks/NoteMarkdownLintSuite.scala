package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.checks.Check.{Detail, Item, Rule, Suggestions}
import com.histmersion.domain.library.formatting.{Format, MarkdownParser}
import com.histmersion.domain.library.sources.Source
import com.histmersion.util.identity.{Origin, Record}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class NoteMarkdownLintSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  private def source(citekey: Citekey, notes: Option[Source.Notes]): Source = Source(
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
    notes = notes,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.of(clock),
    updated = Source.Time.of(clock),
    creator = Creator.Unknown(job = None),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))
  )

  test("note-markdown reports a stored citekey written bare in a note, as master's corpus-wide check did"):
    val shelf = Shelf(
      sources = Vector(
        source(Citekey("zqwalls1990_cited"), None),
        source(Citekey("zqwalls2001_citing"), Some(Source.Notes("As zqwalls1990_cited argues, the walls fell.")))
      ),
      findings = Vector.empty,
      edges = Vector.empty,
      parked = Vector.empty,
      scans = Vector.empty
    )
    val issues = shelf.found(Rule.NoteMarkdown, Suggestions(3), MarkdownParser.tables).collect {
      case Item(citekey, Detail.Formatted(issue)) => citekey -> issue.rule
    }
    assertEquals(issues, Vector(Citekey("zqwalls2001_citing") -> Format.Rule.BareCitekey))
