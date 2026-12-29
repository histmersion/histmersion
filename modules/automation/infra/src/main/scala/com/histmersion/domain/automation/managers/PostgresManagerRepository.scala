package com.histmersion
package domain.automation.managers

import domain.automation.stored.{
  ConfigDocument,
  EventRow,
  HintEffectDocument,
  HintRow,
  HoldDocument,
  ItemRow,
  ItemStateDocument,
  ManagerRow
}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresManagerRepository extends ManagerService.Repository:
  private def decoded[R, A](
      found: Either[Problems, Vector[R]]
  )(model: R => Either[Problems, A]): Either[Problems, Vector[A]] =
    found.flatMap(rows =>
      rows.foldLeft[Either[Problems, Vector[A]]](Right(Vector.empty))((done, row) =>
        for
          kept <- done
          next <- model(row)
        yield kept :+ next
      )
    )

  private def first[A](found: Either[Problems, Vector[A]], table: Schema.Table): Either[Problems, A] =
    found.flatMap(_.headOption.toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(table, Schema.Column("id")))))

  def listed(using ReadTx): Either[Problems, Vector[Manager]] =
    decoded(sql"""${ManagerRow.selected} ORDER BY id COLLATE "C"""".query[ManagerRow.Columns].rows)(ManagerRow.model)

  def found(id: Manager.Id)(using ReadTx): Either[Problems, Option[Manager]] =
    decoded(sql"${ManagerRow.selected} WHERE id = $id ORDER BY id".query[ManagerRow.Columns].rows)(ManagerRow.model)
      .map(_.headOption)

  def inserted(manager: Manager)(using WriteTx): Either[Problems, Boolean] =
    sql"""INSERT INTO agent_managers
      (id, kind, goal_slug, state, pause_runs, config, status_note, cron, next_tick_at, created_at, updated_at, creator)
      VALUES (${manager.id}, ${manager.kind}, ${manager.goal}, ${manager.state.wire}, ${manager.pauseRuns},
        ${ConfigDocument.written(manager.config)}::jsonb, ${manager.status}, ${manager.cron}, ${manager.nextTick},
        ${manager.created}, ${manager.updated}, ${StoredCreator.column(manager.creator)})
      ON CONFLICT (id) DO NOTHING RETURNING id""".query[Manager.Id].rows.map(_.nonEmpty)

  def updated(manager: Manager)(using WriteTx): Either[Problems, Manager] =
    val _ = sql"""UPDATE agent_managers SET state = ${manager.state.wire}, pause_runs = ${manager.pauseRuns},
      config = ${ConfigDocument.written(
        manager.config
      )}::jsonb, status_note = ${manager.status}, cron = ${manager.cron},
      next_tick_at = ${manager.nextTick}, updated_at = ${manager.updated} WHERE id = ${manager.id}""".update.written
    found(manager.id).flatMap(
      _.toRight(NonEmptyVector.one(ManagerService.Refused.Missing(manager.id)))
    )

  def deleted(id: Manager.Id)(using WriteTx): Either[Problems, Boolean] =
    Right(sql"DELETE FROM agent_managers WHERE id = $id".update.written == 1)

  def items(manager: Manager.Id, statuses: Set[Manager.Item.Status])(using
      ReadTx
  ): Either[Problems, Vector[Manager.Item]] =
    decoded(
      sql"""${ItemRow.selected} WHERE manager_id = $manager
        ORDER BY priority DESC, not_before ASC NULLS FIRST, id""".query[ItemRow.Columns].rows
    )(ItemRow.model).map(_.filter(item => statuses.isEmpty || statuses.contains(item.status)))

  def itemsOf(managers: Set[Manager.Id], statuses: Set[Manager.Item.Status])(using
      ReadTx
  ): Either[Problems, Vector[Manager.Item]] =
    val wanted = managers.toVector
    decoded(
      sql"""${ItemRow.selected} WHERE manager_id = ANY($wanted::text[])
        ORDER BY manager_id COLLATE "C", priority DESC, not_before ASC NULLS FIRST, id""".query[ItemRow.Columns].rows
    )(ItemRow.model).map(_.filter(item => statuses.isEmpty || statuses.contains(item.status)))

  def pace(since: Manager.Time)(using ReadTx): Either[Problems, Vector[Manager.Pace]] =
    sql"""SELECT manager_id,
        count(*) FILTER (WHERE status IN ('pending', 'held', 'active'))::int,
        count(*) FILTER (WHERE status = 'done' AND updated_at > $since)::int,
        max(updated_at) FILTER (WHERE status IN ('done', 'active'))
      FROM manager_items GROUP BY manager_id ORDER BY manager_id COLLATE "C""""
      .query[(Manager.Id, Manager.Pace.Count, Manager.Pace.Count, Option[Manager.Time])]
      .rows
      .map(_.map((manager, open, done, last) => Manager.Pace(manager, open = open, done = done, last = last)))

  def unsettled(using ReadTx): Either[Problems, Vector[Manager.Item]] =
    decoded(
      sql"""${ItemRow.selected} WHERE NOT (status = ANY(${PostgresManagerRepository.settled}::text[]))
        ORDER BY manager_id COLLATE "C", priority DESC, not_before ASC NULLS FIRST, id""".query[ItemRow.Columns].rows
    )(ItemRow.model)

  def settled(kinds: Set[ManagerKindDefinition.Item], window: SettledItems.Window)(using
      ReadTx
  ): Either[Problems, SettledItems] =
    val settled = PostgresManagerRepository.settled
    val known = kinds.toVector
    for
      goals <- sql"""SELECT m.goal_slug,
          max(i.updated_at) FILTER (WHERE i.status = ${Manager.Item.Status.Done.wire}),
          (count(*) FILTER (WHERE i.status = ANY(${PostgresManagerRepository.failing}::text[])))::int,
          (count(*) FILTER (WHERE coalesce(jsonb_typeof(i.hold -> 'untilApproval'), 'null') <> 'null'))::int
        FROM manager_items i JOIN agent_managers m ON m.id = i.manager_id
        WHERE m.goal_slug IS NOT NULL AND i.status = ANY($settled::text[])
        GROUP BY m.goal_slug ORDER BY m.goal_slug COLLATE "C""""
        .query[(Goal.Slug, Option[Manager.Time], SettledItems.Count, SettledItems.Count)]
        .rows
      recent <- decoded(
        sql"""${ItemRow.selected} WHERE status = ANY($settled::text[]) AND run_id IS NOT NULL
          AND kind = ANY($known::text[])
          ORDER BY date_trunc('milliseconds', updated_at) DESC, id DESC LIMIT $window"""
          .query[ItemRow.Columns]
          .rows
      )(ItemRow.model)
    yield SettledItems(
      goals.map { (goal, lastDone, failed, waiting) =>
        goal -> SettledItems.Summary(lastDone, failed = failed, waiting = waiting)
      }.toMap,
      recent
    )

  def item(id: Manager.Item.Id)(using ReadTx): Either[Problems, Option[Manager.Item]] =
    decoded(sql"${ItemRow.selected} WHERE id = $id ORDER BY id".query[ItemRow.Columns].rows)(ItemRow.model)
      .map(_.headOption)

  def lockedItem(id: Manager.Item.Id)(using WriteTx): Either[Problems, Option[Manager.Item]] =
    decoded(sql"${ItemRow.selected} WHERE id = $id ORDER BY id FOR UPDATE".query[ItemRow.Columns].rows)(ItemRow.model)
      .map(_.headOption)

  def itemFor(key: Manager.Item.Key)(using ReadTx): Either[Problems, Option[Manager.Item]] =
    decoded(
      sql"""${ItemRow.selected} WHERE manager_id = ${key.manager} AND kind = ${key.kind} AND target = ${key.target}
        ORDER BY id""".query[ItemRow.Columns].rows
    )(ItemRow.model).map(_.headOption)

  def insertedItem(added: Manager.Item.Added, at: Manager.Time)(using WriteTx): Either[Problems, Manager.Item] =
    first(
      sql"""INSERT INTO manager_items (manager_id, kind, target, status, priority, not_before, state, origin,
        created_at, updated_at) VALUES (${added.key.manager}, ${added.key.kind}, ${added.key.target},
        ${Manager.Item.Status.Pending.wire}, ${added.priority}, ${added.notBefore},
        ${ItemStateDocument.written(added.state)}::jsonb, ${added.origin.wire}, $at, $at) RETURNING id"""
        .query[Manager.Item.Id]
        .rows,
      Schema.Table("manager_items")
    ).flatMap(id => item(id).flatMap(_.toRight(NonEmptyVector.one(ManagerService.Refused.MissingItem(id)))))

  def changed(id: Manager.Item.Id, change: Manager.Item.Change, at: Manager.Time)(using
      WriteTx
  ): Either[Problems, Manager.Item] =
    val _ = sql"""UPDATE manager_items SET status = ${change.status.wire}, run_id = ${change.run},
      evaluated_run = ${change.evaluated}, not_before = ${change.notBefore},
      hold = ${change.hold.map(HoldDocument.written)}::jsonb, state = ${ItemStateDocument.written(change.state)}::jsonb,
      outcome = ${change.outcome}, attempts = ${change.attempts}, failures = ${change.failures},
      priority = ${change.priority}, updated_at = $at WHERE id = $id""".update.written
    item(id).flatMap(_.toRight(NonEmptyVector.one(ManagerService.Refused.MissingItem(id))))

  def appended(event: Manager.Event.Written, at: Manager.Time)(using WriteTx): Either[Problems, Manager.Event] =
    first(
      sql"""INSERT INTO manager_events (manager_id, item_id, run_id, at, kind, text)
        VALUES (${event.manager}, ${event.item}, ${event.run}, $at, ${event.kind.wire}, ${event.text})
        RETURNING id, manager_id, item_id, run_id::uuid, at, kind, text""".query[EventRow.Columns].rows,
      Schema.Table("manager_events")
    ).flatMap(EventRow.model)

  def events(manager: Manager.Id, before: Option[Manager.Event.Id], limit: Manager.Event.Limit)(using
      ReadTx
  ): Either[Problems, Vector[Manager.Event]] =
    val count = Manager.Event.Limit.count(limit)
    val found = before match
      case Some(last) =>
        sql"""${EventRow.selected} WHERE manager_id = $manager AND id < $last ORDER BY id DESC LIMIT $count"""
          .query[EventRow.Columns]
          .rows
      case None =>
        sql"""${EventRow.selected} WHERE manager_id = $manager ORDER BY id DESC LIMIT $count"""
          .query[EventRow.Columns]
          .rows
    decoded(found)(EventRow.model)

  def pruned(before: Manager.Time)(using WriteTx): Either[Problems, Vector[Manager.Event.Id]] =
    sql"DELETE FROM manager_events WHERE at < $before RETURNING id".query[Manager.Event.Id].rows.map(_.sorted)

  def hinted(hint: Manager.Hint.Written, at: Manager.Time, creator: Creator)(using
      WriteTx
  ): Either[Problems, Manager.Hint] =
    first(
      sql"""INSERT INTO manager_hints (manager_id, item_id, text, effect, author, standing, created_at, creator)
        VALUES (${hint.manager}, ${hint.item}, ${hint.text}, ${hint.effect.map(HintEffectDocument.written)}::jsonb,
        ${hint.author}, ${hint.standing == Manager.Hint.Standing.Standing}, $at, ${StoredCreator.column(creator)})
        RETURNING id""".query[Manager.Hint.Id].rows,
      Schema.Table("manager_hints")
    ).flatMap(id => this.hint(id).flatMap(_.toRight(NonEmptyVector.one(ManagerService.Refused.MissingHint(id)))))

  def hint(id: Manager.Hint.Id)(using ReadTx): Either[Problems, Option[Manager.Hint]] =
    decoded(sql"${HintRow.selected} WHERE id = $id ORDER BY id".query[HintRow.Columns].rows)(HintRow.model)
      .map(_.headOption)

  def hints(manager: Manager.Id, listed: Manager.Hint.Listed)(using ReadTx): Either[Problems, Vector[Manager.Hint]] =
    val retired = listed match
      case Manager.Hint.Listed.Live  => sql"retired_at IS NULL"
      case Manager.Hint.Listed.Every => sql"TRUE"
    decoded(
      sql"""${HintRow.selected} WHERE manager_id = $manager AND $retired ORDER BY id""".query[HintRow.Columns].rows
    )(HintRow.model)

  def effected(id: Manager.Hint.Id, effect: Manager.Hint.Effect)(using
      WriteTx
  ): Either[Problems, Option[Manager.Hint]] =
    val _ =
      sql"UPDATE manager_hints SET effect = ${HintEffectDocument.written(effect)}::jsonb WHERE id = $id".update.written
    hint(id)

  def retired(id: Manager.Hint.Id, at: Manager.Time)(using WriteTx): Either[Problems, Option[Manager.Hint]] =
    val _ = sql"UPDATE manager_hints SET retired_at = COALESCE(retired_at, $at) WHERE id = $id".update.written
    hint(id)

  def live(manager: Manager.Id, item: Option[Manager.Item.Id])(using ReadTx): Either[Problems, Vector[Manager.Hint]] =
    decoded(
      sql"""${HintRow.selected} h WHERE h.manager_id = $manager AND h.retired_at IS NULL
        AND (h.item_id IS NULL OR h.item_id = $item)
        AND (h.standing OR NOT EXISTS (SELECT 1 FROM manager_hint_uses u WHERE u.hint_id = h.id))
        ORDER BY h.id""".query[HintRow.Columns].rows
    )(HintRow.model)

  def used(hints: Vector[Manager.Hint.Id], run: EntityId[RunJobs.Row])(using
      WriteTx
  ): Either[Problems, Vector[Manager.Hint.Id]] =
    decoded(Right(hints.distinct.sorted))(hint =>
      sql"""INSERT INTO manager_hint_uses (hint_id, run_id) VALUES ($hint, $run)
        ON CONFLICT DO NOTHING RETURNING hint_id""".query[Manager.Hint.Id].rows
    ).map(_.flatten)

object PostgresManagerRepository:
  private def settled: Vector[Manager.Item.Status.Wire] =
    Manager.Item.Status.values.toVector.filter(Manager.Item.Status.settled).map(_.wire)

  private def failing: Vector[Manager.Item.Status.Wire] =
    Manager.Item.Status.values.toVector.filter(SettledItems.failing).map(_.wire)
