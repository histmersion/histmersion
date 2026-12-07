package com.histmersion.domain.library.findings.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.findings.stored.FindingRow.Malformed
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

final case class FindingRow(
    id: Finding.Id,
    uid: Id[Record],
    key: FindingRow.Key,
    claim: Finding.Claim,
    region: Option[Finding.Region],
    latitude: Option[FindingRow.Degrees],
    longitude: Option[FindingRow.Degrees],
    period: Option[String],
    periodName: Option[Finding.PeriodName],
    tags: Vector[Finding.Tag],
    confidence: Option[String],
    significance: Option[String],
    creator: String,
    created: Option[Finding.Time],
    updated: Finding.Time,
    origin: Id[Origin]
):
  def finding: Either[Malformed, Finding] =
    for
      citekey <- Citekey.lift.parsed(key).left.map(_ => Malformed.BadCitekey)
      point <- FindingRow.point(latitude = latitude, longitude = longitude)
      span <- period.fold[Either[Malformed, Option[Period]]](Right(None))(text =>
        PeriodDb.period(text).map(Some(_)).toRight(Malformed.BadPeriod)
      )
      sureness <- confidence.fold[Either[Malformed, Option[Finding.Confidence]]](Right(None))(word =>
        FindingRow.confidence(word).map(Some(_)).toRight(Malformed.UnknownConfidence)
      )
      weight <- significance.fold[Either[Malformed, Option[Finding.Significance]]](Right(None))(word =>
        FindingRow.significance(word).map(Some(_)).toRight(Malformed.UnknownSignificance)
      )
      by <- StoredCreator.read(creator).toRight(Malformed.UnreadableCreator)
    yield Finding(
      id = id,
      uid = uid,
      citekey = citekey,
      claim = claim,
      region = region,
      point = point,
      period = span,
      periodName = periodName,
      tags = tags,
      confidence = sureness,
      significance = weight,
      creator = by,
      created = created,
      updated = updated,
      origin = origin
    )

object FindingRow:
  type Columns = (
      (Finding.Id, Id[Record], FindingRow.Key, Finding.Claim),
      (Option[Finding.Region], Option[FindingRow.Degrees], Option[FindingRow.Degrees], Option[String]),
      (Option[Finding.PeriodName], Vector[Finding.Tag], Option[String], Option[String]),
      (String, Option[Finding.Time], Finding.Time, Id[Origin])
  )

  def fromTuple(tuple: Columns): FindingRow =
    FindingRow(
      id = tuple._1._1,
      uid = tuple._1._2,
      key = tuple._1._3,
      claim = tuple._1._4,
      region = tuple._2._1,
      latitude = tuple._2._2,
      longitude = tuple._2._3,
      period = tuple._2._4,
      periodName = tuple._3._1,
      tags = tuple._3._2,
      confidence = tuple._3._3,
      significance = tuple._3._4,
      creator = tuple._4._1,
      created = tuple._4._2,
      updated = tuple._4._3,
      origin = tuple._4._4
    )

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]

  def confidence(word: String): Option[Finding.Confidence] = word match
    case "high"      => Some(Finding.Confidence.High)
    case "medium"    => Some(Finding.Confidence.Medium)
    case "low"       => Some(Finding.Confidence.Low)
    case "contested" => Some(Finding.Confidence.Contested)
    case _           => None

  def word(confidence: Finding.Confidence): String = confidence match
    case Finding.Confidence.High      => "high"
    case Finding.Confidence.Medium    => "medium"
    case Finding.Confidence.Low       => "low"
    case Finding.Confidence.Contested => "contested"

  def word(significance: Finding.Significance): String = significance match
    case Finding.Significance.Mention      => "mention"
    case Finding.Significance.Discussion   => "discussion"
    case Finding.Significance.Analysis     => "analysis"
    case Finding.Significance.PrimaryTopic => "primary_topic"

  def significance(word: String): Option[Finding.Significance] = word match
    case "mention"       => Some(Finding.Significance.Mention)
    case "discussion"    => Some(Finding.Significance.Discussion)
    case "analysis"      => Some(Finding.Significance.Analysis)
    case "primary_topic" => Some(Finding.Significance.PrimaryTopic)
    case _               => None

  def point(latitude: Option[Degrees], longitude: Option[Degrees]): Either[Malformed, Option[LatLon]] =
    (latitude, longitude) match
      case (Some(north), Some(east)) =>
        Latitude.lift
          .parsed(north)
          .flatMap(lat => Longitude.lift.parsed(east).map(lon => Some(LatLon(lat, lon))))
          .left
          .map(_ => Malformed.BadPoint)
      case (None, None) => Right(None)
      case _            => Left(Malformed.BadPoint)

  enum Malformed derives CanEqual:
    case BadCitekey, BadPoint, BadPeriod, UnknownConfidence, UnknownSignificance, UnreadableCreator

    def column: Schema.Column = this match
      case BadCitekey          => Schema.Column("citekey")
      case BadPoint            => Schema.Column("geom")
      case BadPeriod           => Schema.Column("period")
      case UnknownConfidence   => Schema.Column("confidence")
      case UnknownSignificance => Schema.Column("significance")
      case UnreadableCreator   => Schema.Column("creator")

  def decoded(read: Vector[Either[Malformed, Finding]]): Either[Problems, Vector[Finding]] =
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("findings"), column = malformed.column)
    }
    NonEmptyVector.from(unreadable).toLeft(read.collect { case Right(model) => model })

  def selected: Frag =
    sql"""SELECT id, uid, citekey, claim, region_name, ST_Y(geom), ST_X(geom), period::text, period_name, tags,
                 confidence, significance, creator::text, created_at, updated_at, origin
            FROM findings"""
