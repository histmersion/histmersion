package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresSchedulerRepository extends SchedulerService.Repository:
  private type Stored = (Option[Ranking.Strategy.Wire], Option[SchedulerService.By], Option[Manager.Time])

  def chosen(using ReadTx): Either[Problems, Option[SchedulerService.Chosen]] =
    sql"SELECT scheduler_strategy, scheduler_by, scheduler_at FROM agent_autopilot WHERE id"
      .query[Stored]
      .rows
      .map(_.headOption.flatMap { (wire, by, at) =>
        wire.flatMap(Ranking.Strategy.read).map(SchedulerService.Chosen(_, by, at))
      })

  def chose(strategy: Option[Ranking.Strategy], by: SchedulerService.By, at: Manager.Time)(using
      WriteTx
  ): Either[Problems, Unit] =
    val wire = strategy.map(_.wire)
    val _ = sql"""INSERT INTO agent_autopilot (id, scheduler_strategy, scheduler_by, scheduler_at)
      VALUES (true, $wire, $by, $at)
      ON CONFLICT (id) DO UPDATE SET scheduler_strategy = EXCLUDED.scheduler_strategy,
        scheduler_by = EXCLUDED.scheduler_by, scheduler_at = EXCLUDED.scheduler_at""".update.written
    Right(())
