package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.stored.AttemptRow
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresAttemptRepository extends Attempt.Repository:
  def of(items: Vector[Worklist.Id])(using ReadTx): Either[Problems, Map[Worklist.Id, Vector[Attempt]]] =
    val read = items.distinct.map(item => sql"""SELECT ${AttemptRow.columns} FROM acquire_attempts
      WHERE item_id = $item ORDER BY at DESC, id DESC""".query[AttemptRow.Tuple].rows.map(_.map(AttemptRow.fromTuple)))
    NonEmptyVector
      .from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(read.flatMap(_.toOption.toVector.flatten))
      .map(AttemptRow.decoded)

  def record(item: Worklist.Id, attempt: Attempt, kept: Attempt.Kept)(using WriteTx): Either[Problems, Unit] =
    sql"SELECT id FROM queue_items WHERE id = $item AND list = ${"acquire"} ORDER BY id FOR UPDATE"
      .query[Worklist.Id]
      .rows
      .flatMap(_.headOption.toRight(Worklist.missing(item)))
      .flatMap(_ => attempt.recordable)
      .map { _ =>
        val row = AttemptRow.of(item, attempt)
        val _ = sql"""INSERT INTO acquire_attempts (item_id, at, trigger, generation, outcome, citekey, source,
          answers, failure, oa, legacy_reason, legacy_checks)
          VALUES ($item, ${row.at}, ${row.trigger}, ${row.generation}, ${row.outcome}, ${row.citekey}, ${row.source},
            ${row.answers}::jsonb, ${row.failure}::jsonb, ${row.oa}::jsonb, ${row.note}, ${row.checks})""".update.written
        val _ = sql"""DELETE FROM acquire_attempts WHERE item_id = $item AND id IN
          (SELECT id FROM acquire_attempts WHERE item_id = $item ORDER BY at DESC, id DESC OFFSET greatest(1, $kept::int))""".update.written
      }
