package com.histmersion
package domain.library.stored.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.findings.stored.FindingRow
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class FindingLine(
    uid: Id[Record],
    origin: Id[Origin],
    sourceUid: Id[Record],
    id: Finding.Id,
    claim: Finding.Claim,
    region: Option[Finding.Region],
    lon: Option[Longitude],
    lat: Option[Latitude],
    period: Option[SourceLine.Range],
    periodName: Option[Finding.PeriodName],
    tags: Vector[Finding.Tag],
    confidence: Option[String],
    significance: Option[String],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model(citekey: Citekey, line: Bundle.File.Lines): Either[Problems, Finding] =
    decoded(line).map { fields =>
      this
        .into[Finding]
        .withFieldConst(_.citekey, citekey)
        .withFieldConst(_.period, fields.period)
        .withFieldConst(_.point, fields.point)
        .withFieldConst(_.confidence, fields.confidence)
        .withFieldConst(_.significance, fields.significance)
        .withFieldConst(_.creator, fields.creator)
        .withFieldConst(_.created, None)
        .withFieldRenamed(_.updatedAt, _.updated)
        .transform
    }

  def checked(line: Bundle.File.Lines): Either[Problems, Unit] = decoded(line).map(_ => ())

  private def decoded(line: Bundle.File.Lines): Either[Problems, FindingLine.Fields] =
    for
      span <- period.fold[Either[Problems, Option[Period]]](Right(None))(
        _.model(Entry.Name("entities/findings.ndjson"), line).map(Some(_))
      )
      sureness <- confidence.fold[Either[Problems, Option[Finding.Confidence]]](Right(None))(word =>
        FindingRow.confidence(word).map(Some(_)).toRight(FindingLine.invalid(line))
      )
      importance <- significance.fold[Either[Problems, Option[Finding.Significance]]](Right(None))(word =>
        FindingRow.significance(word).map(Some(_)).toRight(FindingLine.invalid(line))
      )
      point <- (lat, lon) match
        case (Some(north), Some(east)) => Right(Some(LatLon(north, east)))
        case (None, None)              => Right(None)
        case _                         => Left(FindingLine.invalid(line))
      by <- creator.fold[Option[Creator]](Some(Creator.unrecorded))(_.creator).toRight(FindingLine.invalid(line))
    yield FindingLine.Fields(span, point, sureness, importance, by)

object FindingLine:
  final private case class Fields(
      period: Option[Period],
      point: Option[LatLon],
      confidence: Option[Finding.Confidence],
      significance: Option[Finding.Significance],
      creator: Creator
  )
  def of(finding: Finding, source: Id[Record]): FindingLine = finding
    .into[FindingLine]
    .withFieldConst(_.sourceUid, source)
    .withFieldComputed(_.period, _.period.map(SourceLine.Range.of))
    .withFieldComputed(_.confidence, _.confidence.map(FindingRow.word))
    .withFieldComputed(_.significance, _.significance.map(FindingRow.word))
    .withFieldComputed(_.creator, value => Some(StoredCreator.of(value.creator)))
    .withFieldComputed(_.lat, _.point.map(_.latitude))
    .withFieldComputed(_.lon, _.point.map(_.longitude))
    .withFieldRenamed(_.updated, _.updatedAt)
    .withFieldConst(_.rev, None)
    .transform

  private def invalid(line: Bundle.File.Lines): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Entry.Name("entities/findings.ndjson"), line))
