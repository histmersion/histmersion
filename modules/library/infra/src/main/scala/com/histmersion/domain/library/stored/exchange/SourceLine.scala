package com.histmersion
package domain.library.stored.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.sources.Source
import domain.library.sources.stored.SourceRow
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class SourceLine(
    uid: Id[Record],
    origin: Id[Origin],
    citekey: Citekey,
    title: Source.Title,
    authors: Vector[Source.Author],
    doi: Option[Source.Doi],
    year: Option[Year],
    venue: Option[Source.Venue],
    status: String,
    topics: Vector[Source.Topic],
    regions: Vector[Source.Region],
    tags: Vector[Source.Tag],
    period: Option[SourceLine.Range],
    summary: Option[Source.Summary],
    notes: Option[Source.Notes],
    provenance: Option[Source.Provenance],
    citedByCount: Option[Source.Count],
    influentialCitations: Option[Source.Count],
    addedDate: Source.Added,
    bodySha256: Option[Bundle.Digest],
    originalSha256: Option[Bundle.Digest],
    originalExt: Option[String],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    isbns: Option[Vector[Source.Isbn]],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def carriedOriginal: Option[Bundle.Digest] = originalSha256.filter(_ => originalExt.isDefined)

  def model(line: Bundle.File.Lines): Either[Problems, Source] =
    for
      standing <- SourceRow.status(status).toRight(SourceLine.invalid(line))
      span <- period.fold[Either[Problems, Option[Period]]](Right(None))(
        _.model(Entry.Name("entities/sources.ndjson"), line).map(Some(_))
      )
      by <- creator.fold[Option[Creator]](Some(Creator.unrecorded))(_.creator).toRight(SourceLine.invalid(line))
    yield this
      .into[Source]
      .withFieldConst(_.status, standing)
      .withFieldConst(_.period, span)
      .withFieldConst(_.creator, by)
      .withFieldRenamed(_.citedByCount, _.citedBy)
      .withFieldRenamed(_.influentialCitations, _.influential)
      .withFieldRenamed(_.addedDate, _.added)
      .withFieldRenamed(_.updatedAt, _.updated)
      .withFieldComputed(_.sha256, _.originalSha256.map(Source.Sha256.lift.carried(_)))
      .withFieldConst(_.licence, None)
      .withFieldConst(_.calibre, None)
      .transform

object SourceLine:
  final case class Range(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec:
    def model(entry: Entry.Name, line: Bundle.File.Lines): Either[Problems, Period] =
      start
        .zip(end)
        .toRight(NonEmptyVector.one(Bundle.Refused.OpenSpan(entry, line, Bundle.Corrected.Field("period"))))
        .flatMap((first, last) => Period.from(start = first, end = last))

  object Range:
    def of(period: Period): Range = Range(start = Some(period.start), end = Some(period.end))

  def of(
      source: Source,
      body: Option[Bundle.Digest],
      original: Option[Bundle.Digest],
      extension: Option[String],
      isbns: Vector[Source.Isbn]
  ): SourceLine =
    source
      .into[SourceLine]
      .withFieldComputed(_.status, value => SourceRow.word(value.status))
      .withFieldComputed(_.period, _.period.map(Range.of))
      .withFieldComputed(_.creator, value => Some(StoredCreator.of(value.creator)))
      .withFieldRenamed(_.citedBy, _.citedByCount)
      .withFieldRenamed(_.influential, _.influentialCitations)
      .withFieldRenamed(_.added, _.addedDate)
      .withFieldRenamed(_.updated, _.updatedAt)
      .withFieldConst(_.bodySha256, body)
      .withFieldConst(_.originalSha256, original)
      .withFieldConst(_.originalExt, extension)
      .withFieldConst(_.isbns, Option.when(isbns.nonEmpty)(isbns))
      .withFieldConst(_.rev, None)
      .transform

  private def invalid(line: Bundle.File.Lines): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Entry.Name("entities/sources.ndjson"), line))
