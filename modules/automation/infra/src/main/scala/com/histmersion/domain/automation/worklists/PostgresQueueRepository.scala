package com.histmersion
package domain.automation.worklists

import domain.automation.goals.GoalService
import domain.automation.stored.QueueRecordRow
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.Bundle
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import hearth.kindlings.optics.syntax.*

final class PostgresQueueRepository extends QueueService.Repository:
  def tally(list: QueueItem.List)(using ReadTx): Either[Problems, QueueItem.Tally] =
    sql"""SELECT (count(*) FILTER (WHERE status = ${QueueItem.Status.Open.wire}))::int,
                 max(updated_at) FILTER (WHERE status <> ${QueueItem.Status.Note.wire})
            FROM queue_items WHERE list = ${list.wire}"""
      .query[(QueueItem.Tally.Open, Option[Bundle.Time])]
      .rows
      .map(_.headOption.fold(QueueItem.Tally.of(Vector.empty))((open, latest) => QueueItem.Tally(open, latest)))

  def remove(uid: Id[Record], expected: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    val count = sql"DELETE FROM queue_items WHERE uid = $uid AND updated_at = $expected".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(GoalService.Refused.Concurrent))

  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], QueueItem.Text]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, text FROM queue_items WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], QueueItem.Text)]
      .rows
      .map(_.toMap)
  def listed(list: QueueItem.List)(using ReadTx): Either[Problems, Vector[QueueItem]] =
    parsed(sql"${QueueRecordRow.selected} WHERE list = ${list.wire} ORDER BY id")

  def scoped(list: QueueItem.List, scope: QueueItem.Scope)(using ReadTx): Either[Problems, Vector[QueueItem]] =
    val within = scope match
      case QueueItem.Scope.Listed(QueueItem.Breadth.All)  => sql"TRUE"
      case QueueItem.Scope.Listed(QueueItem.Breadth.Open) => sql"status = ${QueueItem.Status.Open.wire}"
      case QueueItem.Scope.ForGoal(goal, linked, breadth) =>
        val open = breadth match
          case QueueItem.Breadth.All  => sql"TRUE"
          case QueueItem.Breadth.Open => sql"status = ${QueueItem.Status.Open.wire}"
        sql"""status <> ${QueueItem.Status.Note.wire} AND $open
          AND (goal_slug = $goal OR id::text = ANY($linked::text[]))"""
      case QueueItem.Scope.ForJob(job) =>
        sql"status <> ${QueueItem.Status.Note.wire} AND (created_job = $job OR closed_job = $job)"
    parsed(sql"${QueueRecordRow.selected} WHERE list = ${list.wire} AND $within ORDER BY id")

  def paged(list: QueueItem.List, page: QueueItem.Page)(using ReadTx): Either[Problems, QueueItem.Paged] =
    val kept = list.wire
    val note = QueueItem.Status.Note.wire
    val open = page.breadth match
      case QueueItem.Breadth.All  => sql""
      case QueueItem.Breadth.Open => sql" AND status = ${QueueItem.Status.Open.wire}"
    val older = page.before.fold(sql"")(id => sql""" AND (created_at, id) <
               (SELECT created_at, id FROM queue_items WHERE id = $id AND list = $kept AND status <> $note)""")
    for
      entries <- parsed(
        sql"""${QueueRecordRow.selected} WHERE list = $kept AND status <> $note$open$older
              ORDER BY created_at DESC, id DESC LIMIT ${page.size} + 1"""
      )
      notes <- page.before match
        case Some(_) => Right(Vector.empty)
        case None    =>
          page.breadth match
            case QueueItem.Breadth.Open => Right(Vector.empty)
            case QueueItem.Breadth.All  =>
              parsed(sql"${QueueRecordRow.selected} WHERE list = $kept AND status = $note ORDER BY id")
    yield QueueItem.Paged.of(newestFirst = entries, notes = notes, size = page.size)

  def located(id: QueueItem.Id)(using WriteTx): Either[Problems, Option[QueueItem]] =
    parsed(sql"${QueueRecordRow.selected} WHERE id = $id ORDER BY id FOR UPDATE").map(_.headOption)

  def changed(value: QueueItem)(using WriteTx): Either[Problems, Unit] =
    val count =
      sql"""UPDATE queue_items SET text = ${value.text}, topic = ${value.topic}, status = ${value.status.wire},
        reason = ${value.reason}, goal_slug = ${value.goal}, closed_job = ${value.closedJob},
        actor = ${value.actor.map(_.wire)}, done_at = ${value.doneAt}, updated_at = ${value.mark.updated}
        WHERE id = ${value.id}""".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(QueueItem.Refused.Missing(value.id)))

  def deleted(id: QueueItem.Id)(using WriteTx): Either[Problems, Unit] =
    val count = sql"DELETE FROM queue_items WHERE id = $id".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(QueueItem.Refused.Missing(id)))

  def cleared(list: QueueItem.List)(using WriteTx): Either[Problems, Vector[QueueItem.Id]] =
    sql"DELETE FROM queue_items WHERE list = ${list.wire} RETURNING id".query[QueueItem.Id].rows.map(_.sorted)

  def snapshot(using ReadTx): Either[Problems, Vector[QueueItem]] = parsed(sql"${QueueRecordRow.selected} ORDER BY uid")

  def mentioning(needles: Vector[QueueItem.Needle])(using ReadTx): Either[Problems, Vector[QueueItem]] =
    parsed(
      sql"""${QueueRecordRow.selected} WHERE status <> ${QueueItem.Status.Note.wire}
        AND EXISTS (SELECT 1 FROM unnest($needles::text[]) AS n(needle)
          WHERE strpos(lower(text || ' ' || coalesce(reason, '')), lower(n.needle)) > 0)
        ORDER BY id"""
    ).map(found => QueueService.Worklog.mentioned(found, needles))

  private def parsed(selection: Frag)(using ReadTx): Either[Problems, Vector[QueueItem]] =
    selection
      .query[QueueRecordRow.Columns]
      .rows
      .map(_.map(QueueRecordRow.fromTuple))
      .flatMap { found =>
        val parsed = found.map(_.model)
        NonEmptyVector
          .from(parsed.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
          .toLeft(parsed.flatMap(_.toOption))
      }

  def insert(value: QueueItem)(using WriteTx): Either[Problems, QueueItem] =
    sql"""INSERT INTO queue_items (uid, origin, list, text, topic, status, reason, created_at, done_at, updated_at, creator, actor, goal_slug, created_job, closed_job)
      VALUES (${value.mark.uid}, ${value.mark.origin}, ${value.list.wire}, ${value.text}, ${value.topic}, ${value.status.wire}, ${value.reason},
        ${value.createdAt}, ${value.doneAt}, ${value.mark.updated}, ${StoredCreator.column(
        value.mark.creator
      )}, ${value.actor.map(_.wire)}, ${value.goal}, ${value.createdJob}, ${value.closedJob})
      ON CONFLICT (uid) DO NOTHING RETURNING id"""
      .query[QueueItem.Id]
      .rows
      .flatMap(_.headOption.toRight(NonEmptyVector.one(GoalService.Refused.Concurrent)))
      .map(id => value.modify(_.id).setTo(id))

  def put(value: QueueItem, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit] = expected match
    case None     => insert(value).map(_ => ())
    case Some(at) =>
      val changed =
        sql"""UPDATE queue_items SET origin = ${value.mark.origin}, list = ${value.list.wire}, text = ${value.text}, topic = ${value.topic},
        status = ${value.status.wire}, reason = ${value.reason}, created_at = ${value.createdAt}, done_at = ${value.doneAt}, updated_at = ${value.mark.updated},
        actor = ${value.actor.map(_.wire)}, goal_slug = ${value.goal}
        WHERE uid = ${value.mark.uid} AND updated_at = $at""".update.written
      if changed == 0 then Left(NonEmptyVector.one(GoalService.Refused.Concurrent)) else Right(())
