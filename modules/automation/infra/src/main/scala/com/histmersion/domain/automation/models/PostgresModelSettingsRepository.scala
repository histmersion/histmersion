package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentRole
import domain.automation.stored.StoredLimit
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresModelSettingsRepository extends ModelSettingsService.Repository:
  def saved(using ReadTx): Either[Problems, ModelSettings] =
    for
      chains <- sql"""SELECT role, models FROM agent_role_chains ORDER BY role COLLATE "C""""
        .query[(AgentRole.Name, Vector[ModelRef.Wire])]
        .rows
      fallthrough <- sql"""SELECT role, fallthrough FROM agent_role_fallthrough ORDER BY role COLLATE "C""""
        .query[(AgentRole.Name, Boolean)]
        .rows
      allowances <- sql"""SELECT target, limits::text, reserve_pct FROM agent_allowances ORDER BY target COLLATE "C""""
        .query[(Allowance.Target.Wire, String, Int)]
        .rows
    yield ModelSettings(
      chains = chains
        .flatMap(row => AgentRole.named(row._1).map(_ -> PostgresModelSettingsRepository.chain(row._2)))
        .toMap,
      fallthrough = fallthrough
        .flatMap((name, allowed) =>
          AgentRole
            .named(name)
            .map(_ -> (if allowed then Chain.Fallthrough.Allowed else Chain.Fallthrough.Refused))
        )
        .toMap,
      allowances = allowances.map((target, limits, reserve) =>
        ModelSettings.Saved(target, PostgresModelSettingsRepository.allowance(target, limits, reserve))
      )
    )

  def chainPut(role: AgentRole, chain: Chain)(using WriteTx): Either[Problems, Unit] =
    val wires = chain.models.map(_.wire)
    val _ = sql"""INSERT INTO agent_role_chains (role, models) VALUES (${role.name}, $wires::text[])
      ON CONFLICT (role) DO UPDATE SET models = EXCLUDED.models, updated_at = now()""".update.written
    Right(())

  def chainDelete(role: AgentRole)(using WriteTx): Either[Problems, ModelSettings.Reset] =
    Right(
      PostgresModelSettingsRepository.reset(sql"DELETE FROM agent_role_chains WHERE role = ${role.name}".update.written)
    )

  def fallthroughPut(role: AgentRole, fallthrough: Chain.Fallthrough)(using WriteTx): Either[Problems, Unit] =
    val allowed = fallthrough == Chain.Fallthrough.Allowed
    val _ = sql"""INSERT INTO agent_role_fallthrough (role, fallthrough) VALUES (${role.name}, $allowed)
      ON CONFLICT (role) DO UPDATE SET fallthrough = EXCLUDED.fallthrough, updated_at = now()""".update.written
    Right(())

  def fallthroughDelete(role: AgentRole)(using WriteTx): Either[Problems, ModelSettings.Reset] =
    Right(
      PostgresModelSettingsRepository.reset(
        sql"DELETE FROM agent_role_fallthrough WHERE role = ${role.name}".update.written
      )
    )

  def allowancePut(allowance: Allowance)(using WriteTx): Either[Problems, Unit] =
    val target = allowance.target.wire
    val limits = StoredLimit.written(allowance.limits.map(PostgresModelSettingsRepository.storedOf))
    val reserve = Allowance.Reserve.percent(allowance.reserve)
    val _ = sql"""INSERT INTO agent_allowances (target, limits, reserve_pct) VALUES ($target, $limits::jsonb, $reserve)
      ON CONFLICT (target) DO UPDATE SET limits = EXCLUDED.limits, reserve_pct = EXCLUDED.reserve_pct, updated_at = now()""".update.written
    Right(())

  def allowanceDelete(target: Allowance.Target)(using WriteTx): Either[Problems, ModelSettings.Reset] =
    val wire = target.wire
    Right(PostgresModelSettingsRepository.reset(sql"DELETE FROM agent_allowances WHERE target = $wire".update.written))

object PostgresModelSettingsRepository:
  private def reset(deleted: Int): ModelSettings.Reset =
    if deleted > 0 then ModelSettings.Reset.Removed else ModelSettings.Reset.Unchanged

  private def chain(wires: Vector[ModelRef.Wire]): Either[Problems, Chain] =
    val read = wires.map(ModelRef.Wire.parsed)
    NonEmptyVector.from(read.collect { case Left(misread) => misread }) match
      case Some(problems) => Left(problems)
      case None           => Chain.of(read.collect { case Right(ref) => ref })

  private def allowance(target: Allowance.Target.Wire, limits: String, reserve: Int): Either[Problems, Allowance] =
    for
      at <- Allowance.Target.Wire.parsed(target).left.map(NonEmptyVector.one)
      stored <- StoredLimit.read(limits)
      read <- limitsOf(stored)
      kept <- Allowance.Reserve.of(reserve).left.map(NonEmptyVector.one)
      allowance <- Allowance.of(at, read, kept).left.map(NonEmptyVector.one)
    yield allowance

  private def storedOf(limit: Limit): StoredLimit =
    StoredLimit(
      StoredLimit.Amount.of(Limit.Amount.value(limit.amount)),
      StoredLimit.Word.of(Measure.word(limit.measure)),
      StoredLimit.Span.lift.carried(limit.window.text)
    )

  private def limitsOf(stored: Vector[StoredLimit]): Either[Problems, Vector[Limit]] =
    val read = stored.map(limitOf)
    NonEmptyVector.from(read.collect { case Left(misread) => misread }).toLeft(read.collect { case Right(ok) => ok })

  private def limitOf(stored: StoredLimit): Either[Misread, Limit] =
    for
      measure <- Measure
        .named(StoredLimit.Word.text(stored.measure))
        .toRight(
          Misread.Unknown(Misread.What.Measure, Misread.Text.from(stored.measure), Misread.Text.all("tokens", "usd"))
        )
      amount <- StoredLimit.Amount
        .finite(stored.amount)
        .toRight(Misread.Unreadable(Misread.What.Amount, Misread.Text.of("NaN"), Misread.Text.all("500000")))
      window <- Window.Text.rolling(Window.Text.lift.carried(stored.window))
      limit <- Limit.of(Limit.Amount.of(amount), measure, window)
    yield limit
