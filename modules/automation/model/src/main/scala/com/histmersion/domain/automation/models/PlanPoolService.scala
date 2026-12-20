package com.histmersion
package domain.automation.models

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState

import io.github.iltotore.iron.constraint.any.Pure

trait PlanPoolService:
  def readings(pool: PlanPool): Either[Problems, Vector[PlanReading]]
  def record(pool: PlanPool, readings: Vector[PlanReading]): Either[Problems, Unit]
  def state(pool: PlanPool): Either[Problems, PlanStanding.State]
  def hold(pool: PlanPool, held: PlanStanding.Held): Either[Problems, PlanStanding.Held]
  def floorsSet(pool: PlanPool, floors: PlanFloors): Either[Problems, PlanFloors]
  def floorsReset(pool: PlanPool): Either[Problems, ModelSettings.Reset]
  def refuse(
      pool: PlanPool,
      refusal: Option[PlanStanding.Refusal],
      planType: Option[PlanStanding.PlanType]
  ): Either[Problems, Unit]
  def attempted(pool: PlanPool, attempt: PlanPoolService.Attempt): Either[Problems, Unit]
  def attempts(pool: PlanPool, since: Spend.At): Either[Problems, PlanPoolService.Attempts]

object PlanPoolService:
  enum Mode derives CanEqual:
    case Probe, AppServer

  enum Trigger derives CanEqual:
    case Pick, Paused, Command, Schedule

  enum Result derives CanEqual:
    case Read, Failed

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[models] def of(count: Int): Count = carry(count)

  final case class Attempt(at: Spend.At, mode: Mode, trigger: Trigger, result: Result, detail: Detail) derives CanEqual

  final case class Attempts(count: Count, last: Option[Attempt]) derives CanEqual

  final case class Pools(
      readings: Map[PlanPool, Vector[PlanReading]],
      states: Map[PlanPool, PlanStanding.State],
      attempts: Map[PlanPool, Vector[Attempt]]
  )

  object Pools:
    def none: Pools = Pools(Map.empty, Map.empty, Map.empty)

  trait Repository:
    def readings(pool: PlanPool)(using ReadTx): Either[Problems, Vector[PlanReading]]
    def record(pool: PlanPool, reading: PlanReading)(using WriteTx): Either[Problems, Unit]
    def state(pool: PlanPool)(using ReadTx): Either[Problems, PlanStanding.State]
    def held(pool: PlanPool, held: PlanStanding.Held)(using WriteTx): Either[Problems, Unit]
    def floors(pool: PlanPool, floors: Option[PlanFloors.Spec])(using WriteTx): Either[Problems, Unit]
    def refused(
        pool: PlanPool,
        refusal: Option[PlanStanding.Refusal],
        planType: Option[PlanStanding.PlanType]
    )(using WriteTx): Either[Problems, Unit]
    def attempted(pool: PlanPool, attempt: Attempt)(using WriteTx): Either[Problems, Unit]
    def attempts(pool: PlanPool, since: Spend.At)(using ReadTx): Either[Problems, Attempts]

  def apply(transactor: Transactor, repository: Repository): PlanPoolService = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends PlanPoolService:
    def readings(pool: PlanPool): Either[Problems, Vector[PlanReading]] = transactor.read(repository.readings(pool))

    def record(pool: PlanPool, readings: Vector[PlanReading]): Either[Problems, Unit] =
      transactor.write(
        readings.foldLeft[Either[Problems, Unit]](Right(()))((before, reading) =>
          before.flatMap(_ => repository.record(pool, reading))
        )
      )

    def state(pool: PlanPool): Either[Problems, PlanStanding.State] = transactor.read(repository.state(pool))

    def hold(pool: PlanPool, held: PlanStanding.Held): Either[Problems, PlanStanding.Held] =
      transactor.write(repository.held(pool, held)).map(_ => held)

    def floorsSet(pool: PlanPool, floors: PlanFloors): Either[Problems, PlanFloors] =
      transactor.write(repository.floors(pool, Some(floors.spec))).map(_ => floors)

    def floorsReset(pool: PlanPool): Either[Problems, ModelSettings.Reset] =
      transactor.write(
        repository
          .state(pool)
          .flatMap(before => repository.floors(pool, None).map(_ => InMemory.reset(before.floors.isDefined)))
      )

    def refuse(
        pool: PlanPool,
        refusal: Option[PlanStanding.Refusal],
        planType: Option[PlanStanding.PlanType]
    ): Either[Problems, Unit] =
      transactor.write(repository.refused(pool, refusal, planType))

    def attempted(pool: PlanPool, attempt: Attempt): Either[Problems, Unit] =
      transactor.write(repository.attempted(pool, attempt))

    def attempts(pool: PlanPool, since: Spend.At): Either[Problems, Attempts] =
      transactor.read(repository.attempts(pool, since))

  final class InMemory(state: SharedState[Pools]) extends PlanPoolService:
    def readings(pool: PlanPool): Either[Problems, Vector[PlanReading]] =
      Right(PlanReading.newest(state.get().readings.getOrElse(pool, Vector.empty)))

    def record(pool: PlanPool, readings: Vector[PlanReading]): Either[Problems, Unit] = state.atomically {
      val _ = state.updateAndGet(pools =>
        Pools(
          pools.readings.updated(pool, PlanReading.newest(pools.readings.getOrElse(pool, Vector.empty) ++ readings)),
          pools.states,
          pools.attempts
        )
      )
      Right(())
    }

    def state(pool: PlanPool): Either[Problems, PlanStanding.State] =
      Right(state.get().states.getOrElse(pool, PlanStanding.State.none))

    def hold(pool: PlanPool, held: PlanStanding.Held): Either[Problems, PlanStanding.Held] =
      changed(pool, before => PlanStanding.State(held, before.floors, before.refusal, before.planType)).map(_ => held)

    def floorsSet(pool: PlanPool, floors: PlanFloors): Either[Problems, PlanFloors] =
      changed(
        pool,
        before => PlanStanding.State(before.held, Some(floors.spec), before.refusal, before.planType)
      ).map(_ => floors)

    def floorsReset(pool: PlanPool): Either[Problems, ModelSettings.Reset] =
      changed(pool, before => PlanStanding.State(before.held, None, before.refusal, before.planType))
        .map(before => InMemory.reset(before.floors.isDefined))

    def refuse(
        pool: PlanPool,
        refusal: Option[PlanStanding.Refusal],
        planType: Option[PlanStanding.PlanType]
    ): Either[Problems, Unit] =
      changed(
        pool,
        before => PlanStanding.State(before.held, before.floors, refusal, planType.orElse(before.planType))
      ).map(_ => ())

    def attempted(pool: PlanPool, attempt: Attempt): Either[Problems, Unit] = state.atomically {
      val _ = state.updateAndGet(pools =>
        Pools(
          pools.readings,
          pools.states,
          pools.attempts.updated(pool, pools.attempts.getOrElse(pool, Vector.empty) :+ attempt)
        )
      )
      Right(())
    }

    def attempts(pool: PlanPool, since: Spend.At): Either[Problems, Attempts] =
      val counted =
        state
          .get()
          .attempts
          .getOrElse(pool, Vector.empty)
          .filterNot(each => Spend.At.before(earlier = each.at, later = since))
      Right(Attempts(Count.of(counted.length), counted.sortBy(_.at).lastOption))

    private def changed(
        pool: PlanPool,
        step: PlanStanding.State -> PlanStanding.State
    ): Either[Problems, PlanStanding.State] = state.atomically {
      val before = state.get().states.getOrElse(pool, PlanStanding.State.none)
      val _ =
        state.updateAndGet(pools => Pools(pools.readings, pools.states.updated(pool, step(before)), pools.attempts))
      Right(before)
    }

  object InMemory:
    private[models] def reset(present: Boolean): ModelSettings.Reset =
      if present then ModelSettings.Reset.Removed else ModelSettings.Reset.Unchanged
