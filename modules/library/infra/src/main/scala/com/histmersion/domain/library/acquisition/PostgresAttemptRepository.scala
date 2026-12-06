package com.histmersion.domain.library.acquisition

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.stored.AttemptRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresAttemptRepository extends Attempt.Repository:
  def of(items: Vector[Worklist.Id])(using ReadTx): Either[Problems, Map[Worklist.Id, Vector[Attempt]]] =
    val read = items.distinct.map(item => sql"""SELECT ${AttemptRow.columns} FROM acquire_attempts
      WHERE item_id = $item ORDER BY at DESC, id DESC""".query[AttemptRow.Tuple].rows.map(_.map(AttemptRow.fromTuple)))
    NonEmptyVector
      .from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(read.flatMap(_.toOption.toVector.flatten))
      .flatMap(AttemptRow.decoded)

  def record(item: Worklist.Id, attempt: Attempt, kept: Attempt.Kept)(using WriteTx): Either[Problems, Unit] =
    sql"SELECT id FROM queue_items WHERE id = $item AND list = ${"acquire"} FOR UPDATE"
      .query[Worklist.Id]
      .rows
      .flatMap(_.headOption.toRight(Worklist.missing(item)))
      .map { _ =>
        val row = AttemptRow.of(item, attempt)
        val _ = sql"""INSERT INTO acquire_attempts (item_id, at, trigger, generation, outcome, citekey, source,
          answers, failure, oa, legacy_reason, legacy_checks)
          VALUES ($item, ${row.at}, ${row.trigger}, ${row.generation}, ${row.outcome}, ${row.citekey}, ${row.source},
            ${row.answers}::jsonb, ${row.failure}::jsonb, ${row.oa}::jsonb, ${row.note}, ${row.checks})""".update.written
        val _ = sql"""DELETE FROM acquire_attempts WHERE item_id = $item AND id IN
          (SELECT id FROM acquire_attempts WHERE item_id = $item ORDER BY at DESC, id DESC OFFSET greatest(1, $kept::int))""".update.written
      }
