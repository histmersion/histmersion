package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.util.identity.{Origin, Record}
import hearth.kindlings.optics.syntax.*

final case class Put(
    title: Source.Title,
    authors: Vector[Source.Author],
    doi: Option[Source.Doi],
    year: Option[Year],
    venue: Option[Source.Venue],
    status: Option[Source.Status],
    topics: Vector[Source.Topic],
    regions: Vector[Source.Region],
    tags: Vector[Source.Tag],
    period: Option[Period],
    summary: Option[Source.Summary],
    body: Option[Body.Text],
    notes: Option[Source.Notes],
    citedBy: Option[Source.Count],
    influential: Option[Source.Count],
    provenance: Option[Source.Provenance],
    calibre: Option[Source.CalibreId],
    findings: Vector[Finding.Input],
    edges: Vector[Edge.Input]
):
  def outgoing(citekey: Citekey, formers: Set[Citekey]): Either[Problems, Vector[Edge.Outgoing]] =
    val itself = (formers + citekey).map(Edge.Name.of)
    Edge.Input
      .outgoing(accepted = itself, inputs = edges, part = Edge.Part.Written)
      .flatMap(wanted => Edge.Outgoing.distinct(citekey, itself, wanted))

  def over(existing: Source, at: Source.Time): Source =
    existing
      .modify(_.title)
      .setTo(title)
      .modify(_.authors)
      .setTo(authors)
      .modify(_.doi)
      .setTo(doi.flatMap(_.present))
      .modify(_.year)
      .setTo(year)
      .modify(_.venue)
      .setTo(venue.flatMap(_.present))
      .modify(_.status)
      .setTo(status.getOrElse(Source.Status.Unassessed))
      .modify(_.topics)
      .setTo(topics)
      .modify(_.regions)
      .setTo(regions)
      .modify(_.tags)
      .setTo(tags)
      .modify(_.period)
      .setTo(period)
      .modify(_.summary)
      .setTo(summary)
      .modify(_.notes)
      .setTo(notes)
      .modify(_.citedBy)
      .setTo(citedBy)
      .modify(_.influential)
      .setTo(influential)
      .modify(_.provenance)
      .setTo(provenance)
      .modify(_.calibre)
      .setTo(calibre)
      .modify(_.updated)
      .setTo(at)

  def fresh(citekey: Citekey, made: Put.Made): Source =
    over(
      Source(
        citekey = citekey,
        uid = made.uid,
        title = title,
        authors = Vector.empty,
        doi = None,
        year = None,
        venue = None,
        status = Source.Status.Unassessed,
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
        added = made.added,
        updated = made.at,
        creator = made.creator,
        origin = made.origin
      ),
      made.at
    )

object Put:
  private[sources] def scanned(citekey: Citekey, scan: Body.Text): Put = Put(
    title = Source.Title.lift.carried(citekey),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = Some(Source.Status.Unassessed),
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = Some(scan),
    notes = None,
    citedBy = None,
    influential = None,
    provenance = Some(Source.Provenance("ocr")),
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )

  final case class Made(
      uid: Id[Record],
      origin: Id[Origin],
      creator: Creator,
      added: Source.Added,
      at: Source.Time
  )
