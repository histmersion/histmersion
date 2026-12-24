package com.histmersion
package domain.library

import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.citations.{Edge as WireEdge, Resolved as WireResolved}
import api.library.findings.Finding as WireFinding
import api.library.sources.Source as WireSource
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.formatting.FormatControllers
import domain.library.ingest.Originals
import domain.library.notes.{NotePublication, SourceNote}
import domain.library.sources.{Body, Deletion, Import, Patch, Put, Rename, Source, SourceService}
import kernel.{Newtype, Refusal}
import kernel.boundary.text.Show.shown
import operations.registry.{Caller, RequestedCreator}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class WritingControllers(
    sources: SourceService,
    reads: LibraryControllers,
    notes: SourceNote.Format,
    formatting: FormatControllers,
    notePublication: NotePublication,
    originals: Originals = Originals.none
) extends SharedCapability:
  import WritingControllers.*

  def put(citekey: WireCitekey, asked: WireSource.Put, strict: WireSource.Strict, caller: Caller)(using
      Granted.LibraryWrite
  ): Either[Problems, WireSource.Shown] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      key <- parsed(citekey)
      put <- domain(asked)
      _ <- formatting.gate(put.summary, put.notes, strict)
      written <- sources.put(key, put, creator)
      shown <- reads.source(WireCitekey.lift.carried(written.citekey), WireSource.WithBody(literal = true))
      issues <- formatting.shown(written)
    yield WireSource.Shown(shown.source, shown.findings, issues, shown.illustration)

  def patch(
      citekey: WireCitekey,
      asked: WireSource.Patch,
      strict: WireSource.Strict,
      caller: Caller
  )(using
      Granted.LibraryWrite
  ): Either[Problems, WireSource.Shown] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      key <- parsed(citekey)
      patch <- domain(asked)
      _ <- formatting.gate(patch.summary, patch.notes, strict)
      written <- sources.patch(key, patch, creator)
      shown <- reads.source(WireCitekey.lift.carried(written.citekey), WireSource.WithBody(literal = true))
      issues <- formatting.shown(written)
    yield WireSource.Shown(shown.source, shown.findings, issues, shown.illustration)

  def resolve(caller: Caller)(using Granted.LibraryWrite): Either[Problems, WireResolved] =
    RequestedCreator
      .of(caller)
      .flatMap(sources.resolve)
      .map(moved => WireResolved(WireResolved.Count.lift.carried(moved)))

  def rename(citekey: WireCitekey, asked: WireSource.Rename, caller: Caller)(using
      Granted.LibraryWrite
  ): Either[Problems, WireSource.Renamed] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      key <- parsed(citekey)
      to <- parsed(asked.newCitekey)
      done <- sources.rename(citekey = key, to = to, creator = creator)
      shown <- reads.source(WireCitekey.lift.carried(done.source.citekey), WireSource.WithBody(literal = false))
    yield WireSource.Renamed(
      oldCitekey = WireCitekey.lift.carried(done.from),
      newCitekey = WireCitekey.lift.carried(done.source.citekey),
      source = shown.source,
      counts = counted(done),
      calibreId = done.source.calibre.map(WireSource.CalibreId.lift.carried(_))
    )

  def imported(asked: WireSource.Import, caller: Caller)(using
      Granted.LibraryWrite
  ): Either[Problems, WireSource.Imported] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      plan <- planned(asked)
      done <- sources.imported(plan, creator)
    yield importReport(done)

  def importedWithFigures(asked: WireSource.Import, caller: Caller)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Either[Problems, WireSource.Imported] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      plan <- planned(asked)
      done <- notePublication.publish(plan, asked.figures.getOrElse(Vector.empty), creator)
    yield importReport(done)

  private def planned(asked: WireSource.Import): Either[Problems, Import] =
    val text = SourceNote.Text.lift.carried(asked.text)
    for
      read <- notes.read(text).toRight(NonEmptyVector.one(SourceNote.Problem.Unframed))
      planned <- read.imported(
        text = text,
        asked = asked.citekey.map(SourceNote.Read.Name.lift.carried(_)),
        scan = asked.body.flatMap(Body.Text.lift.carried(_).written),
        edited =
          if asked.force.contains(WireSource.Import.Force(literal = true)) then None
          else asked.mtime.map(Import.Edited.lift.carried(_))
      )
    yield planned

  private def importReport(done: Import.Done): WireSource.Imported = done match
    case Import.Done.Written(_) =>
      WireSource.Imported(
        imported = WireSource.Imported.Count(1),
        failed = Vector.empty,
        edgesResolved = WireSource.Imported.Count(0),
        skipped = Vector.empty
      )
    case Import.Done.Skipped(citekey) =>
      WireSource.Imported(
        imported = WireSource.Imported.Count(0),
        failed = Vector.empty,
        edgesResolved = WireSource.Imported.Count(0),
        skipped = Vector(WireCitekey.lift.carried(citekey))
      )

  def delete(citekey: WireCitekey, asked: WireSource.Delete, caller: Caller)(using
      Granted.LibraryWrite
  ): Either[Problems, WireSource.Deletion] =
    val mode = if asked.apply.contains(WireSource.Delete.Apply(literal = true)) then Deletion.Mode.Apply
    else Deletion.Mode.DryRun
    for
      creator <- RequestedCreator.of(caller)
      key <- parsed(citekey)
      done <- Deletion.Service(sources, originals).delete(citekey = key, mode = mode, creator = creator)
    yield wire(done)

object WritingControllers:
  private object FileFailure extends Newtype[String, Pure]:
    def of(failed: Originals.Failed): T =
      val path = failed.file.path.shown
      val reason =
        if failed.file.area == Originals.Area.Acquired && failed.file.key.segments.size == 1 then path
        else "it could not be removed"
      carry(s"$path: $reason")

  def wire(done: Deletion): WireSource.Deletion =
    WireSource.Deletion(
      citekey = WireCitekey.lift.carried(done.source.citekey),
      title = WireSource.Title.lift.carried(done.source.title),
      applied = done.mode match
        case Deletion.Mode.Apply  => WireSource.Deletion.Applied(literal = true)
        case Deletion.Mode.DryRun => WireSource.Deletion.Applied(literal = false),
      blockers = done.report.blockers.map(blocker =>
        WireSource.Deletion.Blocker(
          kind = wire(blocker.kind),
          id = WireSource.Deletion.Id.lift.carried(blocker.id),
          title = blocker.title.map(WireSource.Deletion.Title.lift.carried(_))
        )
      ),
      counts = done.report.counts.map(count =>
        WireSource.Deletion.Count(part = wire(count.part), rows = WireSource.Deletion.Rows.lift.carried(count.rows))
      ),
      aliases = done.aliases.map(WireCitekey.lift.carried(_)),
      edgesIn = done.edgesIn.map(edge =>
        WireSource.Deletion.Citing(
          src = WireCitekey.lift.carried(edge.from),
          dst = WireCitekey.lift.carried(edge.to),
          kind = LibraryControllers.wire(edge.kind)
        )
      ),
      coverage = done.report.coverage.map(WireSource.Deletion.Coverage.lift.carried(_)),
      files = done.files.map(file => WireSource.Deletion.File.lift.carried(file.path)),
      filesFailed = done.filesFailed.map(failed => WireSource.Deletion.File.lift.carried(FileFailure.of(failed))),
      mentions = done.report.mentions.map(WireSource.Deletion.Mention.lift.carried(_)),
      calibreId = done.source.calibre.map(WireSource.CalibreId.lift.carried(_)),
      logEntry = done.logEntry.map(WireSource.Deletion.LogEntry.lift.carried(_))
    )

  private def wire(kind: Deletion.Kind): WireSource.Deletion.Kind = kind match
    case Deletion.Kind.Article          => WireSource.Deletion.Kind.Article
    case Deletion.Kind.Event            => WireSource.Deletion.Kind.Event
    case Deletion.Kind.EventEdge        => WireSource.Deletion.Kind.EventEdge
    case Deletion.Kind.EventParticipant => WireSource.Deletion.Kind.EventParticipant
    case Deletion.Kind.Job              => WireSource.Deletion.Kind.Job

  private def wire(part: Deletion.Part): WireSource.Deletion.Part = part match
    case Deletion.Part.Findings        => WireSource.Deletion.Part.Findings
    case Deletion.Part.FindingPlaces   => WireSource.Deletion.Part.FindingPlaces
    case Deletion.Part.EdgesOut        => WireSource.Deletion.Part.EdgesOut
    case Deletion.Part.ParkedOut       => WireSource.Deletion.Part.ParkedOut
    case Deletion.Part.EdgesIn         => WireSource.Deletion.Part.EdgesIn
    case Deletion.Part.Chunks          => WireSource.Deletion.Part.Chunks
    case Deletion.Part.Assets          => WireSource.Deletion.Part.Assets
    case Deletion.Part.AssetLinks      => WireSource.Deletion.Part.AssetLinks
    case Deletion.Part.AssetLinksTo    => WireSource.Deletion.Part.AssetLinksTo
    case Deletion.Part.Attestations    => WireSource.Deletion.Part.Attestations
    case Deletion.Part.AttestationsOf  => WireSource.Deletion.Part.AttestationsOf
    case Deletion.Part.Assessments     => WireSource.Deletion.Part.Assessments
    case Deletion.Part.Aliases         => WireSource.Deletion.Part.Aliases
    case Deletion.Part.Identifiers     => WireSource.Deletion.Part.Identifiers
    case Deletion.Part.EventDatings    => WireSource.Deletion.Part.EventDatings
    case Deletion.Part.GoalLinks       => WireSource.Deletion.Part.GoalLinks
    case Deletion.Part.CoverageReasons => WireSource.Deletion.Part.CoverageReasons

  private def counted(done: Rename.Done): WireSource.Renamed.Counts =
    WireSource.Renamed.Counts(
      findings = WireSource.Renamed.Rows.lift.carried(done.findings),
      articles = done.referred.texts.map(text => WireSource.Renamed.Article.lift.carried(text.owner)),
      sources = done.retexted.map(retext => WireCitekey.lift.carried(retext.citekey)),
      links = WireSource.Renamed.Rows.lift.carried(done.links + done.referred.links),
      columns = done.referred.columns.map(column =>
        WireSource.Renamed.Column(
          table = WireSource.Renamed.Table.lift.carried(column.table),
          rows = WireSource.Renamed.Rows.lift.carried(column.rows)
        )
      ),
      edgesPromoted = WireSource.Renamed.Rows.lift.carried(done.promoted)
    )

  private def refused[T](refusal: Refusal[T]): Problems =
    NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype))

  private def parsed(citekey: WireCitekey): Either[Problems, Citekey] =
    Citekey.lift.parsed(citekey).left.map(refused)

  private def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked.fold[Either[Problems, Option[Year]]](Right(None))(written =>
      Year.lift.parsed(written).map(Some(_)).left.map(refused)
    )

  private def span(start: Option[WireYear], end: Option[WireYear]): Either[Problems, Option[Period]] =
    for
      from <- year(start)
      to <- year(end)
      period <- (from, to) match
        case (Some(first), Some(last)) => Period.from(start = first, end = last).map(Some(_))
        case (None, None)              => Right(None)
        case _                         => Left(NonEmptyVector.one(LibraryControllers.Problem.HalfPeriod))
    yield period

  def domain(asked: WireSource.Put): Either[Problems, Put] =
    for
      published <- year(asked.year)
      period <- span(start = asked.periodStart, end = asked.periodEnd)
      found <- findings(asked.findings.getOrElse(Vector.empty))
    yield Put(
      title = Source.Title.lift.carried(asked.title),
      authors = asked.authors.getOrElse(Vector.empty).map(Source.Author.lift.carried(_)),
      doi = asked.doi.map(Source.Doi.lift.carried(_)),
      year = published,
      venue = asked.venue.map(Source.Venue.lift.carried(_)),
      status = asked.status.map(status),
      topics = asked.topics.getOrElse(Vector.empty).map(Source.Topic.lift.carried(_)),
      regions = asked.regions.getOrElse(Vector.empty).map(Source.Region.lift.carried(_)),
      tags = asked.tags.getOrElse(Vector.empty).map(Source.Tag.lift.carried(_)),
      period = period,
      summary = asked.summary.map(Source.Summary.lift.carried(_)),
      body = asked.body.map(Body.Text.lift.carried(_)),
      notes = asked.notes.map(Source.Notes.lift.carried(_)),
      citedBy = asked.citedByCount.map(Source.Count.lift.carried(_)),
      influential = asked.influentialCitations.map(Source.Count.lift.carried(_)),
      provenance = asked.provenance.map(Source.Provenance.lift.carried(_)),
      calibre = asked.calibreId.map(Source.CalibreId.lift.carried(_)),
      findings = found,
      edges = asked.edges.getOrElse(Vector.empty).map(edge)
    )

  def domain(asked: WireSource.Patch): Either[Problems, Patch] =
    val edit = asked.metadata
    val nulled = Vector(
      cleared(edit.flatMap(_.year), Patch.Field.Year),
      cleared(edit.flatMap(_.venue), Patch.Field.Venue),
      cleared(edit.flatMap(_.doi), Patch.Field.Doi),
      cleared(edit.flatMap(_.provenance), Patch.Field.Provenance),
      cleared(edit.flatMap(_.calibreId), Patch.Field.Calibre)
    ).flatten
    for
      title <- required(edit.flatMap(_.title), LibraryControllers.Problem.Required.Title)
      authors <- required(edit.flatMap(_.authors), LibraryControllers.Problem.Required.Authors)
      kept <- required(edit.flatMap(_.status), LibraryControllers.Problem.Required.Status)
      published <- year(edit.flatMap(_.year).flatten)
      period <- asked.period match
        case None                => Right(Patch.Edit.Kept)
        case Some(None)          => Right(Patch.Edit.Cleared)
        case Some(Some(written)) =>
          span(start = Some(written.start), end = Some(written.end)).map(
            _.fold[Patch.Edit[Period]](Patch.Edit.Kept)(Patch.Edit.Replaced(_))
          )
      added <- findings(asked.findings.flatMap(_.add).getOrElse(Vector.empty))
      replacing <- asked.findings
        .flatMap(_.replace)
        .fold[Either[Problems, Option[Vector[Finding.Input]]]](Right(None))(inputs => findings(inputs).map(Some(_)))
    yield Patch(
      metadata = Patch.Metadata(
        title = title.map(Source.Title.lift.carried(_)),
        authors = authors.map(_.map(Source.Author.lift.carried(_))),
        year = published,
        venue = edit.flatMap(_.venue).flatten.map(Source.Venue.lift.carried(_)),
        doi = edit.flatMap(_.doi).flatten.map(Source.Doi.lift.carried(_)),
        status = kept.map(status),
        provenance = edit.flatMap(_.provenance).flatten.map(Source.Provenance.lift.carried(_)),
        calibre = edit.flatMap(_.calibreId).flatten.map(Source.CalibreId.lift.carried(_)),
        clear = (edit.flatMap(_.clear).getOrElse(Vector.empty).map(field) ++ nulled).toSet
      ),
      summary = asked.summary.map(Source.Summary.lift.carried(_)),
      body = asked.body.map(Body.Text.lift.carried(_)),
      notes = asked.notes.map(Source.Notes.lift.carried(_)),
      topics = asked.topics.map(_.map(Source.Topic.lift.carried(_))),
      regions = asked.regions.map(_.getOrElse(Vector.empty).map(Source.Region.lift.carried(_))),
      period = period,
      tags = asked.tags.map(tags =>
        Patch.Tags(
          add = tags.add.getOrElse(Vector.empty).map(Source.Tag.lift.carried(_)),
          remove = tags.remove.getOrElse(Vector.empty).map(Source.Tag.lift.carried(_)),
          replace = tags.replace.map(_.map(Source.Tag.lift.carried(_)))
        )
      ),
      findings = asked.findings.map(asking =>
        Patch.Findings(
          add = added,
          remove = asking.remove.getOrElse(Vector.empty).map(Finding.Id.lift.carried(_)),
          replace = replacing
        )
      ),
      edges = asked.edges.map(asking =>
        Patch.Edges(
          add = asking.add.getOrElse(Vector.empty).map(edge),
          remove = asking.remove.getOrElse(Vector.empty).map(edge)
        )
      ),
      expected = asked.ifUpdatedAt.map(Source.Time.lift.carried(_))
    )

  private def edge(asked: WireEdge.Input): Edge.Input =
    Edge.Input(
      to = Edge.Name.lift.carried(asked.dst).trimmed,
      kind = LibraryControllers.kind(asked.kind),
      from = asked.src.flatMap(Edge.Name.lift.carried(_).present)
    )

  private def findings(asked: Vector[WireFinding.Input]): Either[Problems, Vector[Finding.Input]] =
    val (refusals, inputs) = asked.map(finding).partitionMap(identity)
    NonEmptyVector.from(refusals.flatMap(_.toVector)).toLeft(inputs)

  private def finding(asked: WireFinding.Input): Either[Problems, Finding.Input] =
    for
      period <- span(start = asked.periodStart, end = asked.periodEnd)
      point <- located(latitude = asked.lat, longitude = asked.lon)
    yield Finding.Input(
      claim = Finding.Claim.lift.carried(asked.claim),
      region = asked.region.map(Finding.Region.lift.carried(_)),
      point = point,
      period = period,
      periodName = asked.periodName.map(Finding.PeriodName.lift.carried(_)),
      tags = asked.tags.getOrElse(Vector.empty).map(Finding.Tag.lift.carried(_)),
      confidence = asked.confidence.map(confidence),
      significance = asked.significance.map(significance)
    )

  private def located(
      latitude: Option[WireFinding.Degrees],
      longitude: Option[WireFinding.Degrees]
  ): Either[Problems, Option[LatLon]] = (latitude, longitude) match
    case (Some(north), Some(east)) =>
      for
        lat <- Latitude.lift.parsed(north).left.map(refused)
        lon <- Longitude.lift.parsed(east).left.map(refused)
      yield Some(LatLon(lat, lon))
    case _ => Right(None)

  private def confidence(wire: WireFinding.Confidence): Finding.Confidence = wire match
    case WireFinding.Confidence.High      => Finding.Confidence.High
    case WireFinding.Confidence.Medium    => Finding.Confidence.Medium
    case WireFinding.Confidence.Low       => Finding.Confidence.Low
    case WireFinding.Confidence.Contested => Finding.Confidence.Contested

  private def significance(wire: WireFinding.Significance): Finding.Significance = wire match
    case WireFinding.Significance.Mention      => Finding.Significance.Mention
    case WireFinding.Significance.Discussion   => Finding.Significance.Discussion
    case WireFinding.Significance.Analysis     => Finding.Significance.Analysis
    case WireFinding.Significance.PrimaryTopic => Finding.Significance.PrimaryTopic

  private def required[W](
      asked: Option[Option[W]],
      field: LibraryControllers.Problem.Required
  ): Either[Problems, Option[W]] = asked match
    case Some(None) => Left(NonEmptyVector.one(LibraryControllers.Problem.NotClearable(field)))
    case _          => Right(asked.flatten)

  private def cleared[W](asked: Option[Option[W]], field: Patch.Field): Option[Patch.Field] = asked match
    case Some(None) => Some(field)
    case _          => None

  private def field(wire: WireSource.Patch.Field): Patch.Field = wire match
    case WireSource.Patch.Field.Year       => Patch.Field.Year
    case WireSource.Patch.Field.Venue      => Patch.Field.Venue
    case WireSource.Patch.Field.Doi        => Patch.Field.Doi
    case WireSource.Patch.Field.Provenance => Patch.Field.Provenance
    case WireSource.Patch.Field.CalibreId  => Patch.Field.Calibre

  private def status(wire: WireSource.Status): Source.Status = wire match
    case WireSource.Status.Foundational => Source.Status.Foundational
    case WireSource.Status.Current      => Source.Status.Current
    case WireSource.Status.Contested    => Source.Status.Contested
    case WireSource.Status.Superseded   => Source.Status.Superseded
    case WireSource.Status.Debunked     => Source.Status.Debunked
    case WireSource.Status.Retracted    => Source.Status.Retracted
    case WireSource.Status.Unassessed   => Source.Status.Unassessed
