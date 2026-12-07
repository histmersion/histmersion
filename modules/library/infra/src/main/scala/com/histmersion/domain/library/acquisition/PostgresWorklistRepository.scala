package com.histmersion.domain.library.acquisition

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.acquisition.stored.WorklistRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.stored.StoredCreator

final class PostgresWorklistRepository extends Worklist.Repository:
  def list(scope: Worklist.Scope)(using ReadTx): Either[Problems, Vector[Worklist.Item]] =
    val all = scope == Worklist.Scope.All
    sql"""SELECT ${WorklistRow.columns} FROM queue_items
      WHERE list = ${WorklistRow.acquire} AND ($all OR status = ${Worklist.Status.Open.wire}) ORDER BY id"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)

  def find(id: Worklist.Id)(using ReadTx): Either[Problems, Option[Worklist.Item]] =
    sql"SELECT ${WorklistRow.columns} FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire}"
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .map(_.headOption)

  def locked(id: Worklist.Id)(using WriteTx): Either[Problems, Option[Worklist.Item]] =
    sql"SELECT ${WorklistRow.columns} FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire} FOR UPDATE"
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .map(_.headOption)

  def insert(added: Worklist.Added, at: Worklist.Time)(using WriteTx): Either[Problems, Worklist.Item] =
    val item = Worklist.made(Worklist.Id(0), added, at)
    sql"""INSERT INTO queue_items (list, text, topic, status, reason, created_at, done_at, goal_slug,
        created_job, creator, actor)
      VALUES (${WorklistRow.acquire}, ${item.text}, ${item.topic}, ${item.status.wire}, ${item.reason},
        ${item.created}, ${item.done}, ${item.goal}, ${item.createdBy}, ${StoredCreator.written(item.creator)}::jsonb,
        ${item.actor.map(_.wire)}) RETURNING ${WorklistRow.columns}"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .flatMap(_.headOption.toRight(WorklistRow.unreadable(Schema.Column("id"))))

  def transition(item: Worklist.Item)(using WriteTx): Either[Problems, Worklist.Item] =
    sql"""UPDATE queue_items SET text = ${item.text}, topic = ${item.topic}, status = ${item.status.wire},
      reason = ${item.reason}, done_at = ${item.done}, goal_slug = ${item.goal}, closed_job = ${item.closedBy},
      actor = ${item.actor.map(_.wire)} WHERE id = ${item.id} AND list = ${WorklistRow.acquire}
      RETURNING ${WorklistRow.columns}"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .flatMap(_.headOption.toRight(Worklist.missing(item.id)))

  def remove(id: Worklist.Id)(using WriteTx): Either[Problems, Unit] =
    val count = sql"DELETE FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire}".update.written
    Either.cond(count == 1, (), Worklist.missing(id))
