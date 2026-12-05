package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.{Body, Samples, Source}
import com.histmersion.util.identity.Record
import java.time.Instant

object CheckSamples:
  def edges: Citekey = Citekey("zqa2001_edges")
  def nofindings: Citekey = Citekey("zqb2002_nofindings")
  def noperiod: Citekey = Citekey("zqc2003_noperiod")
  def noregions: Citekey = Citekey("zqd2004_noregions")
  def nosummary: Citekey = Citekey("zqe2005_nosummary")
  def unassessed: Citekey = Citekey("zqf2006_unassessed")
  def doia: Citekey = Citekey("zqg2007_doia")
  def doib: Citekey = Citekey("zqh2008_doib")
  def stale: Citekey = Citekey("zqi2009_stale")
  def located: Citekey = Citekey("zqj2010_findings")
  def figures: Citekey = Citekey("zqk2011_figures")
  def tags: Citekey = Citekey("zql2012_tags")
  def noyear: Citekey = Citekey("zqm2013_noyear")
  def mismatch: Citekey = Citekey("zqn2014_mismatch")
  def pipe: Citekey = Citekey("zqo2015_pipe")
  def superseded: Citekey = Citekey("zqp2016_superseded")

  def staleScan: Body.Text =
    Body.Text(
      "# Zqtown\n\n## The walls\n\nThe walls of Zqtown were raised.\n\n## The gate\n\nThe gate faced the sea.\n"
    )

  def figureScan: Body.Text = Body.Text("# F\n\n![a figure](md/zqk/figures/fig1.png)\n")

  private def span: Option[Period] = Period.from(start = Year(-1500L), end = Year(-1200L)).toOption

  private def by: Creator = Creator.Unattributed(Creator.Surface.Rest)

  final case class Written(
      citekey: Citekey,
      title: Source.Title,
      serial: Long,
      year: Option[Year],
      authors: Vector[Source.Author] = Vector(Source.Author("Zqauthor, Ann")),
      doi: Option[Source.Doi] = None,
      status: Source.Status = Source.Status.Current,
      regions: Vector[Source.Region] = Vector(Source.Region("Zqland")),
      tags: Vector[Source.Tag] = Vector(Source.Tag("zq_oracle")),
      period: Option[Period] = span,
      summary: Option[Source.Summary] = Some(Source.Summary("On it.")),
      sha256: Option[Source.Sha256] = None,
      notes: Option[Source.Notes] = None
  ):
    def source: Source = Source(
      citekey = citekey,
      uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 100L, low = serial)),
      title = title,
      authors = authors,
      doi = doi,
      year = year,
      venue = None,
      status = status,
      topics = Vector.empty,
      regions = regions,
      tags = tags,
      period = period,
      citedBy = None,
      influential = None,
      summary = summary,
      notes = notes,
      provenance = None,
      calibre = None,
      sha256 = sha256,
      licence = None,
      added = Source.Added.lift.carried(Samples.Day.of("2026-12-05")),
      updated = Source.Time.lift.carried(Samples.Moment.at("2026-12-05T09:00:00Z")),
      creator = by,
      origin = Samples.origin
    )

  final case class Claimed(
      id: Finding.Id,
      citekey: Citekey,
      serial: Long,
      claim: Finding.Claim = Finding.Claim("a claim"),
      point: Option[LatLon] = Some(LatLon(Latitude(40.0), Longitude(34.6))),
      region: Option[Finding.Region] = Some(Finding.Region("Zqland")),
      period: Option[Period] = span
  ):
    def finding: Finding = Finding(
      id = id,
      uid = Id.v7[Record](Instant.parse("2026-12-05T09:30:00Z"), Id.Random(high = 200L, low = serial)),
      citekey = citekey,
      claim = claim,
      region = region,
      point = point,
      period = period,
      periodName = None,
      tags = Vector.empty,
      confidence = None,
      significance = None,
      creator = by,
      created = None,
      updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-05T09:30:00Z")),
      origin = Samples.origin
    )

  def sources: Vector[Source] = Vector(
    Written(edges, Source.Title("Edges"), 1L, Some(Year(2001L))),
    Written(nofindings, Source.Title("No findings"), 2L, Some(Year(2002L))),
    Written(noperiod, Source.Title("No period"), 3L, Some(Year(2003L)), period = None),
    Written(noregions, Source.Title("No regions"), 4L, Some(Year(2004L)), regions = Vector.empty),
    Written(nosummary, Source.Title("No summary"), 5L, Some(Year(2005L)), summary = Some(Source.Summary("  "))),
    Written(unassessed, Source.Title("Unassessed"), 6L, Some(Year(2006L)), status = Source.Status.Unassessed),
    Written(
      doia,
      Source.Title("Doi A"),
      7L,
      Some(Year(2007L)),
      doi = Some(Source.Doi("10.9999/zq.dup")),
      sha256 = Some(Source.Sha256("AA00"))
    ),
    Written(
      doib,
      Source.Title("Doi B"),
      8L,
      Some(Year(2008L)),
      doi = Some(Source.Doi(" 10.9999/ZQ.DUP")),
      sha256 = Some(Source.Sha256("aa00"))
    ),
    Written(stale, Source.Title("Stale chunks"), 9L, Some(Year(2009L))),
    Written(located, Source.Title("Undated and unlocated"), 10L, Some(Year(2010L))),
    Written(figures, Source.Title("Legacy figures"), 11L, Some(Year(2011L))),
    Written(
      tags,
      Source.Title("Tags"),
      12L,
      Some(Year(2012L)),
      tags = Vector(Source.Tag("zq_tag"), Source.Tag("Zq Oracle"), Source.Tag("-zq--x-"))
    ),
    Written(noyear, Source.Title("No year"), 13L, None),
    Written(mismatch, Source.Title("Year mismatch"), 14L, Some(Year(2016L))),
    Written(
      pipe,
      Source.Title("Author pipe"),
      15L,
      Some(Year(2015L)),
      authors = Vector(Source.Author("Zqauthor, Ann | Zqwriter, Bo"))
    ),
    Written(superseded, Source.Title("Superseded"), 16L, Some(Year(2016L)), status = Source.Status.Superseded)
  ).map(_.source)

  def findings: Vector[Finding] =
    sources.filterNot(_.citekey == nofindings).filterNot(_.citekey == located).zipWithIndex.map { (source, index) =>
      Claimed(Finding.Id.lift.carried(Edge.Name.of(source.citekey)), source.citekey, index.toLong).finding
    } ++ Vector(
      Claimed(Finding.Id("zqj2010_findings#0"), located, 50L, claim = Finding.Claim("an undated claim"), period = None),
      Claimed(
        Finding.Id("zqj2010_findings#1"),
        located,
        51L,
        claim = Finding.Claim("an unlocated claim"),
        point = None,
        region = Some(Finding.Region(" "))
      )
    ).map(_.finding)

  def library: LibraryState = LibraryState(
    sources = sources.map(source => source.citekey -> source).toMap,
    renamed = Map.empty,
    bodies = Map(figures -> Body.cut(figureScan, Body.Length(30))),
    scans = Map(stale -> staleScan, figures -> figureScan),
    edges = Vector.empty,
    unresolved = Vector(
      Edge.Unresolved(from = edges, to = Edge.Name("zqnobody1900_lost"), kind = Edge.Kind.References, creator = by),
      Edge.Unresolved(from = edges, to = Edge.Name("zqb2002"), kind = Edge.Kind.Cites, creator = by)
    ),
    findings = findings
  )
