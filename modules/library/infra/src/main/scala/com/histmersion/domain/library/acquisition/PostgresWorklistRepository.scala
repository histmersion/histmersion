package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.acquisition.stored.WorklistRow
import kernel.boundary.db.NewtypeDb.given
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresWorklistRepository extends Worklist.Repository:
  def acquiring(doi: Work.Doi)(using WriteTx): Either[Problems, Unit] =
    sql"""WITH held AS MATERIALIZED (
      SELECT pg_advisory_xact_lock(hashtext('histmersion.acquire.workflow'), hashtext($doi)))
      SELECT count(*)::int FROM held""".query[Int].rows.map(_ => ())

  def list(scope: Worklist.Scope)(using ReadTx): Either[Problems, Vector[Worklist.Item]] =
    val all = scope == Worklist.Scope.All
    sql"""SELECT ${WorklistRow.columns} FROM queue_items
      WHERE list = ${WorklistRow.acquire} AND ($all OR status = ${Worklist.Status.Open.wire}) ORDER BY id"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)

  def page(window: Worklist.Window)(using ReadTx): Either[Problems, Worklist.Page] =
    val all = window.scope == Worklist.Scope.All
    val older = window.before.fold(sql"")(before => sql" AND id < $before")
    sql"""SELECT ${WorklistRow.columns} FROM queue_items
      WHERE list = ${WorklistRow.acquire} AND ($all OR status = ${Worklist.Status.Open.wire})$older
      ORDER BY id DESC LIMIT ${window.size} + 1"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .map(Worklist.Page.of(window, _))

  def find(id: Worklist.Id)(using ReadTx): Either[Problems, Option[Worklist.Item]] =
    sql"SELECT ${WorklistRow.columns} FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire} ORDER BY id"
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .map(_.headOption)

  def locked(id: Worklist.Id)(using WriteTx): Either[Problems, Option[Worklist.Item]] =
    sql"SELECT ${WorklistRow.columns} FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire} ORDER BY id FOR UPDATE"
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .map(_.headOption)

  def insert(added: Worklist.Added, at: Worklist.Time)(using WriteTx): Either[Problems, Worklist.Item] =
    val item = Worklist.made(Worklist.Id(0), added, at)
    sql"""WITH inserted AS (INSERT INTO queue_items (list, text, topic, status, reason, created_at, done_at, goal_slug,
        created_job, creator, actor)
      VALUES (${WorklistRow.acquire}, ${item.text}, ${item.topic}, ${item.status.wire}, ${item.reason},
        ${item.created}, ${item.done}, ${item.goal}, ${item.createdBy}, ${StoredCreator.column(item.creator)},
        ${item.actor.map(
        _.wire
      )}) RETURNING ${WorklistRow.columns}) SELECT ${WorklistRow.columns} FROM inserted ORDER BY id"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .flatMap(_.headOption.toRight(WorklistRow.unreadable(Schema.Column("id"))))

  def transition(item: Worklist.Item)(using WriteTx): Either[Problems, Worklist.Item] =
    sql"""WITH updated AS (UPDATE queue_items SET text = ${item.text}, topic = ${item.topic}, status = ${item.status.wire},
      reason = ${item.reason}, done_at = ${item.done}, goal_slug = ${item.goal}, closed_job = ${item.closedBy},
      actor = ${item.actor.map(_.wire)} WHERE id = ${item.id} AND list = ${WorklistRow.acquire}
      RETURNING ${WorklistRow.columns}) SELECT ${WorklistRow.columns} FROM updated ORDER BY id"""
      .query[WorklistRow.Tuple]
      .rows
      .map(_.map(WorklistRow.fromTuple))
      .flatMap(WorklistRow.decoded)
      .flatMap(_.headOption.toRight(Worklist.missing(item.id)))

  def remove(id: Worklist.Id)(using WriteTx): Either[Problems, Unit] =
    val count = sql"DELETE FROM queue_items WHERE id = $id AND list = ${WorklistRow.acquire}".update.written
    Either.cond(count == 1, (), Worklist.missing(id))
