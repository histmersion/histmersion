package com.histmersion
package domain.automation.goals

import domain.automation.stored.{GoalRecordRow, GoalWatch, WorkProposal}
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.Bundle
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.scalaland.chimney.dsl.*

final class PostgresGoalRepository extends GoalService.Repository:
  def known(slug: Goal.Slug)(using ReadTx): Either[Problems, Boolean] =
    sql"SELECT EXISTS (SELECT 1 FROM goals WHERE slug = $slug)".query[Boolean].rows.map(_.contains(true))

  def queueLinks(slug: Goal.Slug)(using ReadTx): Either[Problems, Vector[QueueItem.Text]] =
    sql"""SELECT x.ref FROM goal_links x
      WHERE x.kind = ${Goal.Link.Kind.QueueItem.wire} AND x.goal_slug = coalesce(
        (SELECT goal_slug FROM goal_aliases WHERE alias = $slug), $slug)
      ORDER BY x.ref COLLATE "C"
      """.query[QueueItem.Text].rows

  def worklist(refs: Vector[QueueItem.Text], slugs: Vector[Goal.Slug])(using
      ReadTx
  ): Either[Problems, GoalService.Worklist] =
    for
      labels <-
        if slugs.isEmpty then Right(Vector.empty)
        else sql"""SELECT asked.slug, g.title FROM unnest($slugs::text[]) AS asked(slug)
            JOIN goals g ON g.slug = coalesce((SELECT goal_slug FROM goal_aliases WHERE alias = asked.slug), asked.slug)
            GROUP BY asked.slug, g.title ORDER BY asked.slug COLLATE "C", g.title COLLATE "C"
            """.query[(Goal.Slug, Goal.Title)].rows.map(_.map(GoalService.Label.apply))
      links <-
        if refs.isEmpty then Right(Vector.empty)
        else
          sql"""SELECT x.ref, g.slug, g.title FROM goal_links x JOIN goals g ON g.slug = x.goal_slug
            WHERE x.kind = ${Goal.Link.Kind.QueueItem.wire} AND x.ref = ANY($refs::text[])
            ORDER BY x.ref COLLATE "C", g.title COLLATE "C", g.slug COLLATE "C"
            """
            .query[(QueueItem.Text, Goal.Slug, Goal.Title)]
            .rows
            .map(_.map((ref, slug, title) => GoalService.ItemLink(ref, GoalService.Label(slug, title))))
    yield GoalService.Worklist(labels, links)

  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Goal.Slug]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, slug FROM goals WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], Goal.Slug)]
      .rows
      .map(_.toMap)
  def tally(using ReadTx): Either[Problems, GoalService.Tally] =
    sql"SELECT count(*)::int, max(updated_at) FROM goals"
      .query[(GoalService.Tally.Goals, Option[Bundle.Time])]
      .rows
      .map(_.headOption.fold(GoalService.Tally.of(Vector.empty))((goals, latest) => GoalService.Tally(goals, latest)))

  def snapshot(using ReadTx): Either[Problems, GoalService.State] =
    for
      found <- sql"${GoalRecordRow.selected} ORDER BY g.uid"
        .query[GoalRecordRow.Columns]
        .rows
        .map(_.map(GoalRecordRow.fromTuple))
      links <-
        sql"""SELECT g.uid, x.kind, x.ref, x.note, x.created_at FROM goal_links x JOIN goals g ON g.slug = x.goal_slug
        ORDER BY g.uid, x.kind COLLATE "C", x.ref COLLATE "C"
        """
          .query[((Id[Record], Goal.Link.Kind.Wire, Subject), (Option[StoredGoal.Notes], Bundle.Time))]
          .rows
      schedules <-
        sql"""SELECT g.uid, x.kind, x.cron, x.enabled, x.budget_usd FROM goal_schedules x JOIN goals g ON g.slug = x.goal_slug
        ORDER BY g.uid, x.kind COLLATE "C"
        """
          .query[
            ((Id[Record], StoredGoal.ScheduleKind, StoredGoal.Cron), (StoredGoal.Enabled, Option[StoredGoal.Budget]))
          ]
          .rows
      watches <- sql"""SELECT g.uid, m.cron, m.config::text FROM agent_managers m JOIN goals g ON g.slug = m.goal_slug
        WHERE m.kind = ${OpenWork.Text("watch")} AND m.cron IS NOT NULL ORDER BY g.uid, m.id COLLATE "C"
        """
        .query[(Id[Record], StoredGoal.Cron, String)]
        .rows
        .flatMap { records =>
          val decoded = records.map((uid, cron, document) => GoalWatch.read(document, cron).map(uid -> _))
          NonEmptyVector
            .from(decoded.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
            .toLeft(decoded.flatMap(_.toOption))
        }
      aliases <- sql"""SELECT x.alias, g.uid, x.created_at FROM goal_aliases x JOIN goals g ON g.slug = x.goal_slug
        ORDER BY x.alias COLLATE "C"
        """.query[(Goal.Slug, Id[Record], Bundle.Time)].rows
      goals <-
        val parsed = found.map { row =>
          val owned = links.filter(_._1._1 == row.uid)
          val decoded = owned.map(link =>
            Goal.Link.Kind.read(link._1._2).map(StoredGoal.Link(_, link._1._3, link._2._1, link._2._2))
          )
          if decoded.exists(_.isEmpty) then Left(GoalRecordRow.invalid(Schema.Column("kind")))
          else
            row.model(
              decoded.flatten,
              (schedules
                .filter(_._1._1 == row.uid)
                .map(value => StoredGoal.Schedule(value._1._2, value._1._3, value._2._1, value._2._2)) ++ watches
                .filter(_._1 == row.uid)
                .flatMap(_._2))
                .distinctBy(_.kind)
                .sortBy(schedule => Goal.Slug.lift.carried(schedule.kind))(using Goal.Slug.listed)
            )
        }
        NonEmptyVector
          .from(parsed.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
          .toLeft(parsed.flatMap(_.toOption))
    yield GoalService.State(goals, aliases.map((alias, uid, at) => StoredGoal.Alias(alias, uid, at)))

  def put(value: StoredGoal, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit] =
    sql"SELECT slug FROM goals WHERE uid = ${value.mark.uid} ORDER BY uid".query[Goal.Slug].rows.flatMap { labels =>
      if labels.headOption.exists(_ != value.goal.slug) then refused(GoalService.Refused.Concurrent)
      else putFields(value, expected)
    }

  def carried(value: StoredGoal, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit] =
    put(value, expected).map { _ =>
      val _ =
        sql"UPDATE goals SET origin = ${value.mark.origin}, created_at = ${value.createdAt} WHERE uid = ${value.mark.uid}".update.written
    }

  private def putFields(value: StoredGoal, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit] =
    val plan = value.plan.map(_.transformInto[WorkProposal.Plan]).map(writeToString(_))
    val start = value.period.flatMap(_.start)
    val end = value.period.flatMap(_.end)
    val by = StoredCreator.column(value.mark.creator)
    val written = expected match
      case None =>
        sql"""INSERT INTO goals (uid, origin, slug, title, status, notes, tags, regions, period, parent_slug, created_at, updated_at, plan, plan_approved_at, budget_usd, creator)
        SELECT ${value.mark.uid}, ${value.mark.origin}, ${value.goal.slug}, ${value.goal.title}, ${value.goal.status.wire}, ${value.notes}, ${value.tags}::text[], ${value.regions}::text[],
        CASE WHEN ${value.period.isEmpty} THEN NULL ELSE int8range($start, $end + 1) END,
        (SELECT slug FROM goals WHERE uid = ${value.parentUid}), ${value.createdAt}, ${value.mark.updated}, $plan::jsonb, ${value.planApprovedAt}, ${value.budgetUsd}, $by
        WHERE NOT EXISTS (SELECT 1 FROM goal_aliases WHERE alias = ${value.goal.slug}) ON CONFLICT DO NOTHING""".update.written
      case Some(at) =>
        sql"""UPDATE goals SET title = ${value.goal.title}, status = ${value.goal.status.wire}, notes = ${value.notes}, tags = ${value.tags}::text[], regions = ${value.regions}::text[],
        period = CASE WHEN ${value.period.isEmpty} THEN NULL ELSE int8range($start, $end + 1) END,
        parent_slug = (SELECT slug FROM goals WHERE uid = ${value.parentUid}), updated_at = ${value.mark.updated}, plan = $plan::jsonb,
        plan_approved_at = ${value.planApprovedAt}, budget_usd = ${value.budgetUsd} WHERE uid = ${value.mark.uid} AND updated_at = $at""".update.written
    if written == 0 then refused(GoalService.Refused.Concurrent)
    else
      value.links.foreach { link =>
        val _ = sql"""INSERT INTO goal_links (goal_slug, kind, ref, note, created_at, creator)
          VALUES (${value.goal.slug}, ${link.kind.wire}, ${link.ref}, ${link.note}, ${link.createdAt}, ${StoredCreator
            .column(Creator.unrecorded)}) ON CONFLICT DO NOTHING""".update.written
      }
      value.schedules.foreach { schedule =>
        val _ = sql"""INSERT INTO goal_schedules (goal_slug, kind, cron, enabled, budget_usd, last_note, creator)
          VALUES (${value.goal.slug}, ${schedule.kind}, ${schedule.cron}, ${schedule.enabled}, ${schedule.budgetUsd}, ${StoredGoal
            .Notes("brought in by a merge: save it once here to schedule it")}, ${StoredCreator.column(
            Creator.unrecorded
          )}) ON CONFLICT DO NOTHING""".update.written
      }
      val _ = sql"UPDATE goals SET updated_at = ${value.mark.updated} WHERE uid = ${value.mark.uid}".update.written
      Right(())

  def rename(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    for
      before <- snapshot
      old <- before.goals.find(_.mark.uid == uid).toRight(NonEmptyVector.one(GoalService.Refused.Missing))
      _ <-
        if before.goals.exists(_.goal.slug == slug) || before.aliases.exists(a => a.alias == slug && a.goalUid != uid)
        then refused(GoalService.Refused.Taken)
        else Right(())
      _ = sql"DELETE FROM goal_aliases WHERE alias = $slug".update.written
      changed =
        sql"UPDATE goals SET slug = $slug, updated_at = $at WHERE uid = $uid AND updated_at = ${old.mark.updated}".update.written
      _ <- if changed == 0 then refused(GoalService.Refused.Concurrent) else Right(())
      _ <- alias(StoredGoal.Alias(old.goal.slug, uid, at))
    yield ()

  def alias(value: StoredGoal.Alias)(using WriteTx): Either[Problems, Unit] =
    snapshot.flatMap { before =>
      if !before.goals.exists(_.mark.uid == value.goalUid) then refused(GoalService.Refused.Missing)
      else
        val _ = sql"""INSERT INTO goal_aliases (alias, goal_slug, created_at)
          SELECT ${value.alias}, slug, ${value.createdAt} FROM goals WHERE uid = ${value.goalUid}
          AND slug <> ${value.alias} AND NOT EXISTS (SELECT 1 FROM goals WHERE slug = ${value.alias}) ON CONFLICT DO NOTHING""".update.written
        Right(())
    }

  def delete(uid: Id[Record], expected: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    val removed = sql"DELETE FROM goals WHERE uid = $uid AND updated_at = $expected".update.written
    if removed == 0 then refused(GoalService.Refused.Concurrent) else Right(())

  def linking(kind: Goal.Link.Kind, refs: Vector[Subject])(using ReadTx): Either[Problems, Vector[Goal.Link]] =
    sql"""SELECT goal_slug, ref FROM goal_links WHERE kind = ${kind.wire} AND ref = ANY($refs::text[])
      ORDER BY goal_slug COLLATE "C", ref COLLATE "C"
      """
      .query[(Goal.Slug, Subject)]
      .rows
      .map(_.map((goal, ref) => Goal.Link(goal, kind, ref)))

  def unlinked(kind: Goal.Link.Kind, refs: Vector[Subject])(using WriteTx): Either[Problems, Vector[Goal.Link]] =
    sql"""WITH gone AS (DELETE FROM goal_links WHERE kind = ${kind.wire} AND ref = ANY($refs::text[]) RETURNING goal_slug, ref)
      SELECT goal_slug, ref FROM gone ORDER BY goal_slug COLLATE "C", ref COLLATE "C"
      """
      .query[(Goal.Slug, Subject)]
      .rows
      .map(_.map((goal, ref) => Goal.Link(goal, kind, ref)))

  def followed(kind: Goal.Link.Kind, from: Subject, to: Subject)(using WriteTx): Either[Problems, Vector[Goal.Link]] =
    sql"""WITH moved AS (UPDATE goal_links SET ref = $to WHERE kind = ${kind.wire} AND ref = $from
        AND NOT EXISTS (SELECT 1 FROM goal_links held WHERE held.goal_slug = goal_links.goal_slug AND held.kind = ${kind.wire} AND held.ref = $to)
        RETURNING goal_slug, ref)
      SELECT goal_slug, ref FROM moved ORDER BY goal_slug COLLATE "C", ref COLLATE "C"
      """
      .query[(Goal.Slug, Subject)]
      .rows
      .map(_.map((goal, ref) => Goal.Link(goal, kind, ref)))

  def link(uid: Id[Record], link: StoredGoal.Link, at: Bundle.Time)(using
      WriteTx,
      Creator
  ): Either[Problems, Unit] =
    val by = StoredCreator.column(summon[Creator])
    val added = sql"""INSERT INTO goal_links (goal_slug, kind, ref, note, created_at, creator)
      SELECT slug, ${link.kind.wire}, ${link.ref}, ${link.note}, ${link.createdAt}, $by FROM goals WHERE uid = $uid
      ON CONFLICT (goal_slug, kind, ref) DO NOTHING""".update.written
    if added == 0 then
      val _ = sql"""UPDATE goal_links SET note = coalesce(${link.note}, note)
        WHERE goal_slug = (SELECT slug FROM goals WHERE uid = $uid) AND kind = ${link.kind.wire} AND ref = ${link.ref}""".update.written
    else
      val _ = sql"UPDATE goals SET updated_at = $at WHERE uid = $uid".update.written
    Right(())

  def unlink(uid: Id[Record], kind: Goal.Link.Kind, ref: Subject, at: Bundle.Time)(using
      WriteTx
  ): Either[Problems, GoalService.Removal] =
    val removed = sql"""DELETE FROM goal_links
      WHERE goal_slug = (SELECT slug FROM goals WHERE uid = $uid) AND kind = ${kind.wire} AND ref = $ref""".update.written
    if removed == 0 then Right(GoalService.Removal.Absent)
    else
      val _ = sql"UPDATE goals SET updated_at = $at WHERE uid = $uid".update.written
      Right(GoalService.Removal.Removed)

  private def refused(value: GoalService.Refused): Either[Problems, Unit] = Left(NonEmptyVector.one(value))
