package com.histmersion.domain.library.notes.stored

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.{Edge, Neighbor}
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.notes.SourceNote
import com.histmersion.domain.library.sources.{Samples, Source}
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Record
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import munit.FunSuite

final class NoteYamlSuite extends FunSuite:
  import NoteYamlSuite.*

  extension (text: SourceNote.Text) private def shown: String = Written.of(Written.lift.carried(text))

  test("a source's note is master's front matter: every field in its order, null where absent, the findings nested"):
    val note = SourceNote.of(Samples.tell, Vector(walls), neighbors)
    assertEquals(
      NoteYaml().written(note).shown,
      """---
        |citekey: zqalpha1990_tell
        |doi: 10.1234/zq.1990
        |title: The walls of Zqtell
        |authors:
        |- Zqauthor, Ann
        |- Zqwriter, Bo
        |year: 1990
        |venue: Journal of Zq Studies
        |source: openalex
        |calibre_id: null
        |status: contested
        |superseded_by: zqgamma1975_kings
        |topics:
        |- bronze age
        |regions:
        |- Anatolia
        |tags:
        |- zq-trade
        |- zq-oracle
        |period_start: -1450
        |period_end: -1200
        |cited_by_count: 12
        |influential_citations: null
        |summary: Walls and a harbour.
        |findings:
        |- claim: the walls of Zqtell were raised around 1500 BC
        |  region: Zqtell
        |  lat: 40.0
        |  lon: 34.6
        |  period_start: -1450
        |  period_end: -1200
        |  period_name: Zq period
        |  tags:
        |  - zq-claim
        |  confidence: high
        |  significance: primary_topic
        |---
        |""".stripMargin
    )

  test("the notes follow the front matter trimmed, after a blank line; notes of white space only are left out"):
    val bare = SourceNote.of(Samples.cove, Vector.empty, Vector.empty)
    val noted = SourceNote(Samples.cove, Vector.empty, None, Source.Notes("\n  Zqauthor 1950.\n\n").trimmed)
    assert(NoteYaml().written(noted).shown.endsWith("findings: []\n---\n\nZqauthor 1950.\n"))
    assertEquals(Source.Notes(" \n\t").trimmed, None)
    assert(NoteYaml().written(bare).shown.endsWith("superseded_by: null\ntopics: []\n" + tail))

  test("superseded_by is the first source this one names superseding it, never one it supersedes"):
    assertEquals(
      SourceNote.of(Samples.tell, Vector.empty, neighbors).supersededBy,
      Some(Edge.Name("zqgamma1975_kings"))
    )
    assertEquals(SourceNote.of(Samples.tell, Vector.empty, neighbors.take(2)).supersededBy, None)

  test("a written note is read back: every field, the findings, superseded_by and the body"):
    val noted =
      SourceNote(Samples.tell, Vector(walls), Some(Edge.Name("zqgamma1975_kings")), Some(Source.Notes("Notes.")))
    val read = NoteYaml().read(NoteYaml().written(noted))
    assertEquals(read.flatMap(_.citekey), Some(SourceNote.Read.Name("zqalpha1990_tell")))
    assertEquals(read.map(_.title), Some(Some(Samples.tell.title)))
    assertEquals(read.map(_.authors), Some(Samples.tell.authors))
    assertEquals(read.map(_.doi), Some(Samples.tell.doi))
    assertEquals(read.flatMap(_.year), Some(SourceNote.Read.Number(1990L)))
    assertEquals(read.map(_.venue), Some(Samples.tell.venue))
    assertEquals(read.map(_.provenance), Some(Samples.tell.provenance))
    assertEquals(read.map(_.calibre), Some(None))
    assertEquals(read.map(_.status), Some(Some(Source.Status.Contested)))
    assertEquals(read.map(_.supersededBy), Some(Some(Edge.Name("zqgamma1975_kings"))))
    assertEquals(
      read.map(read => (read.topics, read.regions, read.tags)),
      Some((Samples.tell.topics, Samples.tell.regions, Samples.tell.tags))
    )
    assertEquals(
      read.map(_.period),
      Some(
        SourceNote.Read.Span(start = Some(SourceNote.Read.Number(-1450L)), end = Some(SourceNote.Read.Number(-1200L)))
      )
    )
    assertEquals(read.map(read => (read.citedBy, read.influential)), Some((Samples.tell.citedBy, None)))
    assertEquals(read.map(_.summary), Some(Samples.tell.summary))
    assertEquals(read.map(_.body), Some(Some(Source.Notes("Notes."))))
    assertEquals(
      read.map(_.findings),
      Some(
        Vector(
          SourceNote.Read.Noted(
            claim = Some(walls.claim),
            region = walls.region,
            latitude = Some(SourceNote.Read.Degrees(40.0)),
            longitude = Some(SourceNote.Read.Degrees(34.6)),
            period = SourceNote.Read.Span(
              start = Some(SourceNote.Read.Number(-1450L)),
              end = Some(SourceNote.Read.Number(-1200L))
            ),
            periodName = walls.periodName,
            tags = walls.tags,
            confidence = Some(Finding.Confidence.High),
            significance = Some(Finding.Significance.PrimaryTopic)
          )
        )
      )
    )

  test("a status, confidence or significance is read in any case; an unknown word is none; no front matter, no note"):
    val read = NoteYaml().read(
      SourceNote.Text("---\nstatus: Current\nfindings:\n- confidence: LOW\n  significance: aside\n---\n")
    )
    assertEquals(read.map(_.status), Some(Some(Source.Status.Current)))
    assertEquals(read.map(_.findings.map(_.confidence)), Some(Vector(Some(Finding.Confidence.Low))))
    assertEquals(read.map(_.findings.map(_.significance)), Some(Vector(None)))
    assertEquals(NoteYaml().read(SourceNote.Text("---\nstatus: lost\n---\n")).map(_.status), Some(None))
    assertEquals(NoteYaml().read(SourceNote.Text("no front matter")), None)

object NoteYamlSuite:
  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    def of(written: Written): String = unwrap(written)
  private def tail: String =
    """regions: []
      |tags: []
      |period_start: null
      |period_end: null
      |cited_by_count: null
      |influential_citations: null
      |summary: null
      |findings: []
      |---
      |""".stripMargin

  private def neighbor(direction: Neighbor.Direction, kind: Edge.Kind, name: Edge.Name): Neighbor =
    Neighbor(
      direction = direction,
      kind = kind,
      other = Neighbor.Other.Unresolved(name),
      creator = Creator.Unknown(job = None),
      created = None
    )

  def neighbors: Vector[Neighbor] = Vector(
    neighbor(Neighbor.Direction.In, Edge.Kind.SupersededBy, Edge.Name("zqbeta2001_cove")),
    neighbor(Neighbor.Direction.Out, Edge.Kind.References, Edge.Name("zqbeta2001_cove")),
    neighbor(Neighbor.Direction.Out, Edge.Kind.SupersededBy, Edge.Name("zqgamma1975_kings")),
    neighbor(Neighbor.Direction.Out, Edge.Kind.SupersededBy, Edge.Name("zqzeta2010_later"))
  )

  def walls: Finding = Finding(
    id = Finding.Id("zqalpha1990_tell#0"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:05Z"), Id.Random(high = 9L, low = 10L)),
    citekey = Citekey("zqalpha1990_tell"),
    claim = Finding.Claim("the walls of Zqtell were raised around 1500 BC"),
    region = Some(Finding.Region("Zqtell")),
    point = Some(LatLon(Latitude(40.0), Longitude(34.6))),
    period = Samples.lateBronze,
    periodName = Some(Finding.PeriodName("Zq period")),
    tags = Vector(Finding.Tag("zq-claim")),
    confidence = Some(Finding.Confidence.High),
    significance = Some(Finding.Significance.PrimaryTopic),
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-05T09:00:06Z")),
    origin = Samples.origin
  )
