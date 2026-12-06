package com.histmersion.domain.library.acquisition

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.acquisition.stored.CandidateRow
import com.histmersion.domain.library.stored.WatchRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.Schema
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresCandidateRepository extends Candidate.Repository:
  def all(goal: Option[Worklist.Goal])(using ReadTx): Either[Problems, Vector[Candidate]] =
    sql"SELECT ${CandidateRow.columns} FROM source_candidates WHERE ($goal::text IS NULL OR goal = $goal) ORDER BY id"
      .query[CandidateRow.Tuple]
      .rows
      .map(_.map(CandidateRow.fromTuple))
      .flatMap(CandidateRow.decoded)

  def upsert(candidate: Candidate)(using WriteTx): Either[Problems, Candidate] =
    val open = candidate.isOa == Candidate.OpenAccess.Open
    sql"""INSERT INTO source_candidates (goal, doi, title, year, authors, venue, abstract, is_oa, arxiv_id,
        found_by, state, first_seen, last_seen, creator)
      VALUES (${candidate.goal}, ${candidate.doi}, ${candidate.title}, ${candidate.year}::integer, ${candidate.authors},
        ${candidate.venue}, ${candidate.abstractText}, $open, ${candidate.arxivId}, ${candidate.foundBy},
        ${Candidate.State.New.wire}, ${candidate.firstSeen}, ${candidate.lastSeen}, ${StoredCreator.written(
        candidate.creator
      )}::jsonb)
      ON CONFLICT (goal, doi) DO UPDATE SET last_seen = EXCLUDED.last_seen,
        found_by = ARRAY(SELECT DISTINCT found FROM unnest(source_candidates.found_by || EXCLUDED.found_by) found ORDER BY found),
        abstract = coalesce(source_candidates.abstract, EXCLUDED.abstract), is_oa = source_candidates.is_oa OR EXCLUDED.is_oa
      RETURNING ${CandidateRow.columns}"""
      .query[CandidateRow.Tuple]
      .rows
      .map(_.map(CandidateRow.fromTuple))
      .flatMap(CandidateRow.decoded)
      .flatMap(_.headOption.toRight(CandidateRow.unreadable(Schema.Column("id"))))

  def transition(ids: Vector[Candidate.Id], state: Candidate.State)(using WriteTx): Either[Problems, Candidate.Count] =
    if ids.isEmpty then Right(Candidate.Count(0))
    else
      val updated = ids.map(id =>
        sql"UPDATE source_candidates SET state = ${state.wire} WHERE id = $id RETURNING id"
          .query[Candidate.Id]
          .rows
      )
      val errors = updated.flatMap(_.left.toOption.toVector.flatMap(_.toVector))
      NonEmptyVector.from(errors).toLeft(Candidate.Count.ofSize(updated.flatMap(_.toOption.toVector.flatten)))

  def watches(goal: Worklist.Goal)(using ReadTx): Either[Problems, Vector[Candidate.Watch]] =
    sql"""SELECT goal, kind, subject, index_name, watermark, last_run, last_error::text, last_found, creator::text
      FROM candidate_watches WHERE goal = $goal ORDER BY kind, subject, index_name"""
      .query[WatchRow.Tuple]
      .rows
      .map(_.map(WatchRow.fromTuple))
      .flatMap(WatchRow.decoded)

  def record(watch: Candidate.Watch)(using WriteTx): Either[Problems, Candidate.Watch] =
    sql"""INSERT INTO candidate_watches (goal, kind, subject, index_name, watermark, last_run, last_error, last_found, creator)
      VALUES (${watch.key.goal}, ${watch.key.kind.wire}, ${watch.key.subject}, ${watch.key.index}, ${watch.watermark},
        ${watch.lastRun}, ${WatchRow.written(watch.lastError)}::jsonb, ${watch.lastFound}, ${StoredCreator.written(
        watch.creator
      )}::jsonb)
      ON CONFLICT (goal, kind, subject, index_name) DO UPDATE SET
        watermark = coalesce(EXCLUDED.watermark, candidate_watches.watermark), last_run = EXCLUDED.last_run,
        last_error = EXCLUDED.last_error, last_found = EXCLUDED.last_found
      RETURNING goal, kind, subject, index_name, watermark, last_run, last_error::text, last_found, creator::text"""
      .query[WatchRow.Tuple]
      .rows
      .map(_.map(WatchRow.fromTuple))
      .flatMap(WatchRow.decoded)
      .flatMap(_.headOption.toRight(WatchRow.unreadable(Schema.Column("goal"))))
