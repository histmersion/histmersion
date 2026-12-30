package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.Source
import domain.library.stored.StoredNotices
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.Bundle
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

import scala.annotation.tailrec

final class PostgresAssessmentRepository extends AssessmentService.Repository:
  def mirrored()(using ReadTx): Either[Problems, Retraction.Count] =
    sql"SELECT count(*)::int FROM retraction_watch"
      .query[Retraction.Count]
      .rows
      .map(_.headOption.getOrElse(Retraction.Count.of(Vector.empty)))

  def noticed(doi: Work.Doi)(using ReadTx): Either[Problems, Vector[Assessment.Notice]] =
    sql"SELECT nature, reason, date FROM retraction_watch WHERE doi = $doi ORDER BY doi"
      .query[(Option[Assessment.Nature], Option[Assessment.Reason], Option[Assessment.Day])]
      .rows
      .map(_.map((nature, reason, date) => Assessment.Notice(nature, reason, date)))

  def recorded(citekey: Citekey)(using ReadTx): Either[Problems, Option[Assessment.Recorded]] =
    sql"""SELECT verdict, notices::text, cited_by, influential, checked_at, retracted FROM assessments
          WHERE citekey = $citekey ORDER BY citekey"""
      .query[PostgresAssessmentRepository.Stored]
      .rows
      .flatMap(found =>
        found.headOption match
          case None      => Right(None)
          case Some(row) => decoded(citekey, row).map(Some(_))
      )

  def changed(since: Option[Bundle.Time], after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]] =
    sql"""SELECT s.uid, a.citekey, a.creator::text, a.verdict, a.notices::text, a.cited_by, a.influential,
                 a.checked_at, a.retracted
          FROM assessments a JOIN sources s ON s.citekey = a.citekey
          WHERE ($since::timestamptz IS NULL OR a.checked_at > $since)
            AND ($after::uuid IS NULL OR s.uid > $after::uuid)
          ORDER BY s.uid LIMIT $size"""
      .query[((Id[Record], Citekey, String), PostgresAssessmentRepository.Stored)]
      .rows
      .flatMap(found =>
        found.foldLeft[Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]]](Right(Vector.empty))(
          (done, row) =>
            val ((uid, citekey, written), stored) = row
            for
              kept <- done
              recorded <- decoded(citekey, stored)
              creator <- StoredCreator.read(written).toRight(unreadable(Schema.Column("creator")))
            yield kept :+ (uid, recorded, creator)
        )
      )

  private def decoded(
      citekey: Citekey,
      row: PostgresAssessmentRepository.Stored
  ): Either[Problems, Assessment.Recorded] =
    val ((verdict, notices), (citedBy, influential, checked), retracted) = row
    for
      decided <- Assessment.Verdict.values.find(_.wire == verdict).toRight(unreadable(Schema.Column("verdict")))
      read <- StoredNotices.read(notices).toRight(unreadable(Schema.Column("notices")))
    yield Assessment.Recorded(
      Assessment.Record(
        citekey,
        decided,
        read._1,
        read._2,
        citedBy,
        influential,
        if retracted then Assessment.Flag.Flagged else Assessment.Flag.Clear
      ),
      checked
    )

  def mirror(rows: Vector[Retraction])(using WriteTx): Either[Problems, Retraction.Count] =
    val _ = sql"DELETE FROM retraction_watch".update.written
    @tailrec def each(left: List[Retraction]): Unit = left match
      case Nil         => ()
      case row :: rest =>
        val _ = sql"""INSERT INTO retraction_watch (doi, reason, date, nature)
                VALUES (${row.doi}, ${row.notice.reason}, ${row.notice.date}, ${row.notice.nature})
                ON CONFLICT (doi) DO UPDATE SET reason = EXCLUDED.reason, date = EXCLUDED.date,
                nature = EXCLUDED.nature""".update.written
        each(rest)
    each(rows.toList)
    mirrored()

  def record(record: Assessment.Record, creator: Creator, checked: Assessment.Checked)(using
      WriteTx
  ): Either[Problems, Assessment.Checked] =
    sql"SELECT citekey FROM sources WHERE citekey = ${record.citekey} ORDER BY citekey FOR UPDATE"
      .query[Citekey]
      .rows
      .flatMap(found =>
        if found.isEmpty then Left(NonEmptyVector.one(Source.Problem.Missing(record.citekey)))
        else
          val retracted = record.retracted == Assessment.Flag.Flagged
          val _ =
            sql"""INSERT INTO assessments (citekey, checked_at, retracted, notices, cited_by, influential, verdict,
                  creator)
                VALUES (${record.citekey}, $checked, $retracted,
                  ${StoredNotices.written(record.notices, record.updates)}::jsonb, ${record.citedBy},
                  ${record.influential}, ${record.verdict.wire}, ${StoredCreator.column(creator)})
                ON CONFLICT (citekey) DO UPDATE SET checked_at = EXCLUDED.checked_at, retracted = EXCLUDED.retracted,
                  notices = EXCLUDED.notices, cited_by = EXCLUDED.cited_by, influential = EXCLUDED.influential,
                  verdict = EXCLUDED.verdict""".update.written
          Right(checked)
      )

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("assessments"), column = column))

object PostgresAssessmentRepository:
  private type Stored =
    ((Assessment.Verdict.Wire, String), (Option[Work.Count], Option[Source.Count], Assessment.Checked), Boolean)
