package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.acquisition.stored.CandidateRow
import domain.library.stored.WatchRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Schema
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresCandidateRepository extends Candidate.Repository:
  def all(goal: Option[Worklist.Goal])(using ReadTx): Either[Problems, Vector[Candidate]] =
    sql"SELECT ${CandidateRow.columns} FROM source_candidates WHERE ($goal::text IS NULL OR goal = $goal) ORDER BY id"
      .query[CandidateRow.Tuple]
      .rows
      .map(_.map(CandidateRow.fromTuple))
      .flatMap(CandidateRow.decoded)

  def upsert(candidate: Candidate)(using WriteTx): Either[Problems, Candidate] =
    val open = candidate.isOa == Candidate.OpenAccess.Open
    sql"""WITH upserted AS (INSERT INTO source_candidates (goal, doi, title, year, authors, venue, abstract, is_oa, arxiv_id,
        found_by, state, first_seen, last_seen, creator)
      VALUES (${candidate.goal}, ${candidate.doi}, ${candidate.title}, ${candidate.year}::integer, ${candidate.authors},
        ${candidate.venue}, ${candidate.abstractText}, $open, ${candidate.arxivId}, ${candidate.foundBy},
        ${Candidate.State.New.wire}, ${candidate.firstSeen}, ${candidate.lastSeen}, ${StoredCreator.written(
        candidate.creator
      )}::jsonb)
      ON CONFLICT (goal, doi) DO UPDATE SET last_seen = EXCLUDED.last_seen,
        found_by = ARRAY(SELECT DISTINCT found COLLATE "C" FROM unnest(source_candidates.found_by || EXCLUDED.found_by) found ORDER BY found COLLATE "C"),
        abstract = coalesce(source_candidates.abstract, EXCLUDED.abstract), is_oa = source_candidates.is_oa OR EXCLUDED.is_oa
      RETURNING ${CandidateRow.columns}) SELECT ${CandidateRow.columns} FROM upserted ORDER BY id"""
      .query[CandidateRow.Tuple]
      .rows
      .map(_.map(CandidateRow.fromTuple))
      .flatMap(CandidateRow.decoded)
      .flatMap(_.headOption.toRight(CandidateRow.unreadable(Schema.Column("id"))))

  def transition(ids: Vector[Candidate.Id], state: Candidate.State)(using WriteTx): Either[Problems, Candidate.Count] =
    if ids.isEmpty then Right(Candidate.Count(0))
    else
      val updated = ids.map(id =>
        sql"WITH updated AS (UPDATE source_candidates SET state = ${state.wire} WHERE id = $id RETURNING id) SELECT id FROM updated ORDER BY id"
          .query[Candidate.Id]
          .rows
      )
      val errors = updated.flatMap(_.left.toOption.toVector.flatMap(_.toVector))
      NonEmptyVector.from(errors).toLeft(Candidate.Count.ofSize(updated.flatMap(_.toOption.toVector.flatten)))

  def watches(goal: Worklist.Goal)(using ReadTx): Either[Problems, Vector[Candidate.Watch]] =
    sql"""SELECT goal, kind, subject, index_name, watermark, last_run, last_error::text, last_found, creator::text
      FROM candidate_watches WHERE goal = $goal ORDER BY kind COLLATE "C", subject COLLATE "C", index_name COLLATE "C""""
      .query[WatchRow.Tuple]
      .rows
      .map(_.map(WatchRow.fromTuple))
      .flatMap(WatchRow.decoded)

  def record(watch: Candidate.Watch)(using WriteTx): Either[Problems, Candidate.Watch] =
    sql"""WITH upserted AS (INSERT INTO candidate_watches (goal, kind, subject, index_name, watermark, last_run, last_error, last_found, creator)
      VALUES (${watch.key.goal}, ${watch.key.kind.wire}, ${watch.key.subject}, ${watch.key.index}, ${watch.watermark},
        ${watch.lastRun}, ${WatchRow.written(watch.lastError)}::jsonb, ${watch.lastFound}, ${StoredCreator.written(
        watch.creator
      )}::jsonb)
      ON CONFLICT (goal, kind, subject, index_name) DO UPDATE SET
        watermark = coalesce(EXCLUDED.watermark, candidate_watches.watermark), last_run = EXCLUDED.last_run,
        last_error = EXCLUDED.last_error, last_found = EXCLUDED.last_found
      RETURNING goal, kind, subject, index_name, watermark, last_run, last_error::text, last_found, creator::text)
      SELECT goal, kind, subject, index_name, watermark, last_run, last_error::text, last_found, creator::text FROM upserted
      ORDER BY goal COLLATE "C", kind COLLATE "C", subject COLLATE "C", index_name COLLATE "C""""
      .query[WatchRow.Tuple]
      .rows
      .map(_.map(WatchRow.fromTuple))
      .flatMap(WatchRow.decoded)
      .flatMap(_.headOption.toRight(WatchRow.unreadable(Schema.Column("goal"))))
