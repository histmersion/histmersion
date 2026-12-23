package com.histmersion
package domain.automation.autopilot

import domain.automation.managers.Manager
import domain.automation.subjects.Autopilot
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresAutopilotRepository extends AutopilotService.Repository:
  private type Row = (
      (Autopilot.Enabled, AutopilotService.At, AutopilotService.By, Vector[Manager.Id]),
      (
          Option[AutopilotService.At],
          Option[AutopilotService.At],
          Option[AutopilotService.At],
          Option[AutopilotService.At]
      ),
      (Option[AutopilotService.At], Option[AutopilotService.By], Option[AutopilotService.At])
  )

  def read(using ReadTx): Either[Problems, Option[AutopilotService.Record]] =
    sql"""SELECT enabled, changed_at, changed_by, paused,
        last_ensure_at, last_backup_at, last_lint_at, last_digest_at,
        drain_since, drain_by, drained_at
      FROM agent_autopilot WHERE id ORDER BY id"""
      .query[Row]
      .rows
      .map(_.headOption.map(recorded))

  private def recorded(row: Row): AutopilotService.Record =
    val ((enabled, changedAt, changedBy, paused), (ensure, backup, lint, digest), (since, drainBy, drained)) = row
    AutopilotService.Record(
      switch =
        if enabled == Autopilot.Enabled(literal = true) then AutopilotService.Switch.On
        else AutopilotService.Switch.Off,
      changed = Option.unless(changedBy == AutopilotService.By(""))(AutopilotService.Change(changedAt, changedBy)),
      paused = paused,
      drain = since.map(at => AutopilotService.Change(at, drainBy.getOrElse(AutopilotService.By("")))),
      drained = drained,
      cadences = AutopilotService.Cadences(ensure = ensure, backup = backup, lint = lint, digest = digest)
    )

  def write(record: AutopilotService.Record)(using WriteTx): Either[Problems, Unit] =
    val enabled =
      if record.switch == AutopilotService.Switch.On then Autopilot.Enabled(literal = true)
      else Autopilot.Enabled(literal = false)
    val changedAt = record.changed.map(_.at)
    val changedBy = record.changed.map(_.by)
    val since = record.drain.map(_.at)
    val drainBy = record.drain.map(_.by)
    val cadences = record.cadences
    val _ = sql"""INSERT INTO agent_autopilot (id, enabled, changed_at, changed_by, paused,
        last_ensure_at, last_backup_at, last_lint_at, last_digest_at, drain_since, drain_by, drained_at)
      VALUES (true, $enabled, COALESCE($changedAt, now()), COALESCE($changedBy, ''), ${record.paused}::text[],
        ${cadences.ensure}, ${cadences.backup}, ${cadences.lint}, ${cadences.digest}, $since, $drainBy, ${record.drained})
      ON CONFLICT (id) DO UPDATE SET enabled = EXCLUDED.enabled, changed_at = EXCLUDED.changed_at,
        changed_by = EXCLUDED.changed_by, paused = EXCLUDED.paused, last_ensure_at = EXCLUDED.last_ensure_at,
        last_backup_at = EXCLUDED.last_backup_at, last_lint_at = EXCLUDED.last_lint_at,
        last_digest_at = EXCLUDED.last_digest_at, drain_since = EXCLUDED.drain_since,
        drain_by = EXCLUDED.drain_by, drained_at = EXCLUDED.drained_at""".update.written
    Right(())
