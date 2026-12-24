package com.histmersion
package domain.automation.models

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresPlanPoolRepository extends PlanPoolService.Repository:
  import PostgresPlanPoolRepository.*

  def readings(pool: PlanPool)(using ReadTx): Either[Problems, Vector[PlanReading]] =
    val name = pool.pool
    sql"""SELECT limit_id, kind, model, used_pct, resets_at, rejected, observed_at, source
          FROM plan_quota_readings WHERE pool = $name
          ORDER BY limit_id COLLATE "C", kind COLLATE "C", model COLLATE "C""""
      .query[
        (
            (PlanReading.Limit, PlanReading.Kind, String, PlanReading.Percent),
            (Option[Spend.At], Boolean, Spend.At, String)
        )
      ]
      .rows
      .flatMap { rows =>
        val read = rows.map { case ((limit, kind, model, used), (resets, rejected, observed, source)) =>
          sourceOf(source).map(known =>
            PlanReading(
              window = PlanReading.Window(
                limit,
                kind,
                Option.when(model.nonEmpty)(ModelRef.Model.lift.carried(Misread.Text.of(model)))
              ),
              used = used,
              resetsAt = resets,
              rejected = if rejected then PlanReading.Rejected.Rejected else PlanReading.Rejected.Accepted,
              observedAt = observed,
              source = known
            )
          )
        }
        read.collectFirst { case Left(problems) => problems }.toLeft(read.collect { case Right(reading) => reading })
      }

  def record(pool: PlanPool, reading: PlanReading)(using WriteTx): Either[Problems, Unit] =
    val name = pool.pool
    val model = reading.window.model.fold("")(ModelRef.Wire.text(_))
    val rejected = reading.rejected == PlanReading.Rejected.Rejected
    val source = wire(reading.source)
    val _ = sql"""INSERT INTO plan_quota_readings (pool, limit_id, kind, model, used_pct, resets_at, rejected,
                                                   observed_at, source)
          VALUES ($name, ${reading.window.limit}, ${reading.window.kind}, $model, ${reading.used}, ${reading.resetsAt},
                  $rejected, ${reading.observedAt}, $source)
          ON CONFLICT (pool, limit_id, kind, model) DO UPDATE SET used_pct = EXCLUDED.used_pct,
            resets_at = EXCLUDED.resets_at, rejected = EXCLUDED.rejected, observed_at = EXCLUDED.observed_at,
            source = EXCLUDED.source
          WHERE (plan_quota_readings.observed_at, plan_quota_readings.used_pct, plan_quota_readings.rejected,
                 coalesce(plan_quota_readings.resets_at, '-infinity'),
                 CASE plan_quota_readings.source WHEN 'mod' THEN 1 WHEN 'interactive' THEN 2 WHEN 'app-server' THEN 3
                   WHEN 'limit' THEN 4 WHEN 'probe' THEN 5 ELSE 0 END)
              < (EXCLUDED.observed_at, EXCLUDED.used_pct, EXCLUDED.rejected,
                 coalesce(EXCLUDED.resets_at, '-infinity'), ${reading.source.ordinal})""".update.written
    Right(())

  def state(pool: PlanPool)(using ReadTx): Either[Problems, PlanStanding.State] =
    val name = pool.pool
    sql"""SELECT held, floors, refusal -> 0 ->> 'text', refusal_until, plan_type FROM plan_pools WHERE pool = $name"""
      .query[
        (
            (Boolean, Option[PlanFloors.Spec]),
            (Option[PlanStanding.Reason], Option[Spend.At], Option[PlanStanding.PlanType])
        )
      ]
      .rows
      .map(_.headOption.fold(PlanStanding.State.none) { case ((held, floors), (refusal, until, planType)) =>
        PlanStanding.State(
          held = if held then PlanStanding.Held.Held else PlanStanding.Held.Free,
          floors = floors,
          refusal = refusal.map(PlanStanding.Refusal(_, until)),
          planType = planType
        )
      })

  def held(pool: PlanPool, held: PlanStanding.Held)(using WriteTx): Either[Problems, Unit] =
    val name = pool.pool
    val on = held == PlanStanding.Held.Held
    val _ = sql"""INSERT INTO plan_pools (pool, held) VALUES ($name, $on)
          ON CONFLICT (pool) DO UPDATE SET held = EXCLUDED.held, updated_at = now()""".update.written
    Right(())

  def floors(pool: PlanPool, floors: Option[PlanFloors.Spec])(using WriteTx): Either[Problems, Unit] =
    val name = pool.pool
    val _ = sql"""INSERT INTO plan_pools (pool, floors) VALUES ($name, $floors)
          ON CONFLICT (pool) DO UPDATE SET floors = EXCLUDED.floors, updated_at = now()""".update.written
    Right(())

  def refused(
      pool: PlanPool,
      refusal: Option[PlanStanding.Refusal],
      planType: Option[PlanStanding.PlanType]
  )(using WriteTx): Either[Problems, Unit] =
    val name = pool.pool
    val reason = refusal.map(_.reason)
    val until = refusal.flatMap(_.until)
    val _ = sql"""INSERT INTO plan_pools (pool, refusal, refusal_until, plan_type)
          VALUES ($name,
                  CASE WHEN $reason::text IS NULL THEN NULL
                       ELSE jsonb_build_array(jsonb_build_object('group', 'plan', 'case', 'Refused',
                              'data', jsonb_build_object('text', $reason::text), 'text', $reason::text)) END,
                  $until, $planType)
          ON CONFLICT (pool) DO UPDATE SET refusal = EXCLUDED.refusal, refusal_until = EXCLUDED.refusal_until,
            plan_type = coalesce(EXCLUDED.plan_type, plan_pools.plan_type), updated_at = now()""".update.written
    Right(())

  def attempted(pool: PlanPool, attempt: PlanPoolService.Attempt)(using WriteTx): Either[Problems, Unit] =
    val name = pool.pool
    val mode = modeWire(attempt.mode)
    val trigger = triggerWire(attempt.trigger)
    val ok = attempt.result == PlanPoolService.Result.Read
    val _ = sql"""INSERT INTO plan_quota_refreshes (pool, at, mode, trigger, ok, detail)
          VALUES ($name, ${attempt.at}, $mode, $trigger, $ok, ${attempt.detail})""".update.written
    Right(())

  def attempts(pool: PlanPool, since: Spend.At)(using ReadTx): Either[Problems, PlanPoolService.Attempts] =
    val name = pool.pool
    for
      counted <- sql"""SELECT count(*)::int FROM plan_quota_refreshes WHERE pool = $name AND at >= $since"""
        .query[Int]
        .rows
      last <- sql"""SELECT at, mode, trigger, ok, detail FROM plan_quota_refreshes
            WHERE pool = $name AND at >= $since ORDER BY at DESC, id DESC LIMIT 1"""
        .query[((Spend.At, String, String), (Boolean, PlanPoolService.Detail))]
        .rows
      latest <- last.headOption match
        case None                                      => Right(None)
        case Some(((at, mode, trigger), (ok, detail))) =>
          for
            known <- modeOf(mode)
            cause <- triggerOf(trigger)
          yield Some(
            PlanPoolService.Attempt(
              at,
              known,
              cause,
              if ok then PlanPoolService.Result.Read else PlanPoolService.Result.Failed,
              detail
            )
          )
    yield PlanPoolService.Attempts(PlanPoolService.Count.of(counted.headOption.getOrElse(0)), latest)

object PostgresPlanPoolRepository:
  private def wire(source: PlanReading.Source): String = source match
    case PlanReading.Source.Run         => "run"
    case PlanReading.Source.Mod         => "mod"
    case PlanReading.Source.Interactive => "interactive"
    case PlanReading.Source.AppServer   => "app-server"
    case PlanReading.Source.Limit       => "limit"
    case PlanReading.Source.Probe       => "probe"

  private def unreadable(table: Schema.Table, column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = table, column = column))

  private def sourceOf(text: String): Either[Problems, PlanReading.Source] =
    PlanReading.Source.values
      .find(source => wire(source) == text)
      .toRight(unreadable(Schema.Table("plan_quota_readings"), Schema.Column("source")))

  private def modeWire(mode: PlanPoolService.Mode): String = mode match
    case PlanPoolService.Mode.Probe     => "probe"
    case PlanPoolService.Mode.AppServer => "app-server"

  private def modeOf(text: String): Either[Problems, PlanPoolService.Mode] =
    PlanPoolService.Mode.values
      .find(mode => modeWire(mode) == text)
      .toRight(unreadable(Schema.Table("plan_quota_refreshes"), Schema.Column("mode")))

  private def triggerWire(trigger: PlanPoolService.Trigger): String = trigger match
    case PlanPoolService.Trigger.Pick     => "pick"
    case PlanPoolService.Trigger.Paused   => "paused-run"
    case PlanPoolService.Trigger.Command  => "command"
    case PlanPoolService.Trigger.Schedule => "schedule"

  private def triggerOf(text: String): Either[Problems, PlanPoolService.Trigger] =
    PlanPoolService.Trigger.values
      .find(trigger => triggerWire(trigger) == text)
      .toRight(unreadable(Schema.Table("plan_quota_refreshes"), Schema.Column("trigger")))
