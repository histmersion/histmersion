package com.histmersion
package domain.automation.models

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresModelCooldownRepository extends ModelCooldownService.Repository:
  def cooled(cooldown: ModelCooldown)(using WriteTx): Either[Problems, Unit] =
    val model = ModelRef.Wire.written(cooldown.model.wire)
    val _ = sql"""INSERT INTO model_cooldowns (model, until_at, since_at)
          VALUES ($model, ${cooldown.until}, ${cooldown.since})
          ON CONFLICT (model) DO UPDATE SET until_at = EXCLUDED.until_at, since_at = EXCLUDED.since_at
          WHERE (model_cooldowns.since_at, model_cooldowns.until_at)
              < (EXCLUDED.since_at, EXCLUDED.until_at)""".update.written
    Right(())

  def cooling(now: Spend.At)(using ReadTx): Either[Problems, Vector[ModelCooldown]] =
    sql"""SELECT model, until_at, since_at FROM model_cooldowns WHERE until_at > $now
          ORDER BY model COLLATE "C""""
      .query[(String, Spend.At, Spend.At)]
      .rows
      .flatMap { rows =>
        val read = rows.map((model, until, since) =>
          ModelRef.Wire
            .parsed(ModelRef.Wire.lift.carried(Misread.Text.of(model)))
            .map(ref => ModelCooldown(model = ref, until = until, since = since))
            .left
            .map(_ =>
              NonEmptyVector.one(
                DatabaseProblem.Unreadable(table = Schema.Table("model_cooldowns"), column = Schema.Column("model"))
              )
            )
        )
        read.collectFirst { case Left(problems) => problems }.toLeft(read.collect { case Right(cooldown) => cooldown })
      }

  def lifted(cooldown: ModelCooldown)(using WriteTx): Either[Problems, Unit] =
    val model = ModelRef.Wire.written(cooldown.model.wire)
    val _ = sql"""DELETE FROM model_cooldowns
          WHERE model = $model AND until_at = ${cooldown.until} AND since_at = ${cooldown.since}""".update.written
    Right(())
