package com.histmersion.domain.library.sources.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.library.sources.stored.SourceRow.Malformed
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}
import io.github.iltotore.iron.constraint.any.Pure

final case class SourceRow(
    key: SourceRow.Key,
    uid: Id[Record],
    title: Source.Title,
    authors: Vector[Source.Author],
    doi: Option[Source.Doi],
    year: Option[SourceRow.Published],
    venue: Option[Source.Venue],
    status: String,
    topics: Vector[Source.Topic],
    regions: Vector[Source.Region],
    tags: Vector[Source.Tag],
    period: Option[String],
    citedBy: Option[Source.Count],
    influential: Option[Source.Count],
    summary: Option[Source.Summary],
    notes: Option[Source.Notes],
    provenance: Option[Source.Provenance],
    calibre: Option[Source.CalibreId],
    sha256: Option[Source.Sha256],
    licence: Option[Source.Licence],
    added: Source.Added,
    updated: Source.Time,
    creator: String,
    origin: Id[Origin]
):
  def source: Either[Malformed, Source] =
    for
      citekey <- Citekey.lift.parsed(key).left.map(_ => Malformed.BadCitekey)
      published <- year.fold[Either[Malformed, Option[Year]]](Right(None))(written =>
        Year.lift.parsed(written).map(Some(_)).left.map(_ => Malformed.BadYear)
      )
      standing <- SourceRow.status(status).toRight(Malformed.UnknownStatus)
      span <- period.fold[Either[Malformed, Option[Period]]](Right(None))(text =>
        PeriodDb.period(text).map(Some(_)).toRight(Malformed.BadPeriod)
      )
      by <- StoredCreator.read(creator).toRight(Malformed.UnreadableCreator)
    yield Source(
      citekey = citekey,
      uid = uid,
      title = title,
      authors = authors,
      doi = doi,
      year = published,
      venue = venue,
      status = standing,
      topics = topics,
      regions = regions,
      tags = tags,
      period = span,
      citedBy = citedBy,
      influential = influential,
      summary = summary,
      notes = notes,
      provenance = provenance,
      calibre = calibre,
      sha256 = sha256,
      licence = licence,
      added = added,
      updated = updated,
      creator = by,
      origin = origin
    )

object SourceRow:
  type Columns = (
      (
          (SourceRow.Key, Id[Record], Source.Title, Vector[Source.Author]),
          (Option[Source.Doi], Option[SourceRow.Published], Option[Source.Venue], String),
          (Vector[Source.Topic], Vector[Source.Region], Vector[Source.Tag], Option[String])
      ),
      (
          (Option[Source.Count], Option[Source.Count], Option[Source.Summary], Option[Source.Notes]),
          (Option[Source.Provenance], Option[Source.CalibreId], Option[Source.Sha256], Option[Source.Licence]),
          (Source.Added, Source.Time, String, Id[Origin])
      )
  )

  def fromTuple(tuple: Columns): SourceRow =
    SourceRow(
      key = tuple._1._1._1,
      uid = tuple._1._1._2,
      title = tuple._1._1._3,
      authors = tuple._1._1._4,
      doi = tuple._1._2._1,
      year = tuple._1._2._2,
      venue = tuple._1._2._3,
      status = tuple._1._2._4,
      topics = tuple._1._3._1,
      regions = tuple._1._3._2,
      tags = tuple._1._3._3,
      period = tuple._1._3._4,
      citedBy = tuple._2._1._1,
      influential = tuple._2._1._2,
      summary = tuple._2._1._3,
      notes = tuple._2._1._4,
      provenance = tuple._2._2._1,
      calibre = tuple._2._2._2,
      sha256 = tuple._2._2._3,
      licence = tuple._2._2._4,
      added = tuple._2._3._1,
      updated = tuple._2._3._2,
      creator = tuple._2._3._3,
      origin = tuple._2._3._4
    )

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Published = Published.T
  object Published extends Newtype[Long, Pure]

  def status(word: String): Option[Source.Status] = word match
    case "foundational" => Some(Source.Status.Foundational)
    case "current"      => Some(Source.Status.Current)
    case "contested"    => Some(Source.Status.Contested)
    case "superseded"   => Some(Source.Status.Superseded)
    case "debunked"     => Some(Source.Status.Debunked)
    case "retracted"    => Some(Source.Status.Retracted)
    case "unassessed"   => Some(Source.Status.Unassessed)
    case _              => None

  def word(status: Source.Status): String = status match
    case Source.Status.Foundational => "foundational"
    case Source.Status.Current      => "current"
    case Source.Status.Contested    => "contested"
    case Source.Status.Superseded   => "superseded"
    case Source.Status.Debunked     => "debunked"
    case Source.Status.Retracted    => "retracted"
    case Source.Status.Unassessed   => "unassessed"

  enum Malformed derives CanEqual:
    case BadCitekey, UnknownStatus, BadYear, BadPeriod, UnreadableCreator

    def column: Schema.Column = this match
      case BadCitekey        => Schema.Column("citekey")
      case UnknownStatus     => Schema.Column("status")
      case BadYear           => Schema.Column("year")
      case BadPeriod         => Schema.Column("period")
      case UnreadableCreator => Schema.Column("creator")

  def decoded(read: Vector[Either[Malformed, Source]]): Either[Problems, Vector[Source]] =
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("sources"), column = malformed.column)
    }
    val decoded: Vector[Source] = read.collect { case Right(model) => model }
    NonEmptyVector.from(unreadable).toLeft(decoded)

  def selected: Frag =
    sql"""SELECT citekey, uid, title, authors, doi, year, venue, status, topics, regions, tags, period::text,
                 cited_by_count, influential_citations, summary, notes, source, calibre_id, sha256, license,
                 added_date, updated_at, creator::text, origin
            FROM sources"""
