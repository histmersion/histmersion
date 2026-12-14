package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Serial

import hearth.kindlings.optics.syntax.*

import java.time.{Clock, Duration}

trait UpstreamQuotaService:
  def state(): Either[Problems, CoreQuota.State]
  def reserve(
      limits: CoreQuota.Limits,
      purpose: CoreQuota.Purpose
  ): Either[Problems, Either[CoreQuota.Refusal, Duration]]
  def observe(limits: CoreQuota.Limits, reply: CoreQuota.Reply): Either[Problems, CoreQuota.State]

object UpstreamQuotaService:
  trait Repository:
    def load()(using ReadTx): Either[Problems, Option[CoreQuota.State]]
    def locked(now: CoreQuota.Time)(using WriteTx): Either[Problems, CoreQuota.State]
    def save(state: CoreQuota.State)(using WriteTx): Either[Problems, CoreQuota.State]

  def apply(transactor: Transactor, repository: Repository, clock: Clock): UpstreamQuotaService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock)
      extends UpstreamQuotaService:
    private val serial: Serial = Serial()
    private val recent = SharedState(Option.empty[CoreQuota.State])

    def state(): Either[Problems, CoreQuota.State] = serial {
      transactor.read(repository.load()).map(_.getOrElse(CoreQuota.State.fresh(CoreQuota.Time.of(clock))))
    }

    private def locally(stored: CoreQuota.State): CoreQuota.State =
      recent
        .get()
        .fold(stored)(local =>
          stored
            .modify(_.recent)
            .setTo(local.recent)
            .modify(_.grants)
            .setTo(local.grants)
            .modify(_.download)
            .setTo(local.download)
        )

    def reserve(
        limits: CoreQuota.Limits,
        purpose: CoreQuota.Purpose
    ): Either[Problems, Either[CoreQuota.Refusal, Duration]] = serial {
      val now = CoreQuota.Time.of(clock)
      val result = transactor.write(
        repository
          .locked(now)
          .flatMap(stored =>
            CoreQuota.reserve(locally(stored), limits, purpose, now) match
              case Left(refusal) => Right(Left(refusal))
              case Right(grant)  => repository.save(grant.state).map(_ => Right(grant))
          )
      )
      result.map(_.map(grant =>
        recent.set(Some(grant.state))
        grant.delay
      ))
    }

    def observe(limits: CoreQuota.Limits, reply: CoreQuota.Reply): Either[Problems, CoreQuota.State] = serial {
      val now = CoreQuota.Time.of(clock)
      val result = transactor.write(
        repository
          .locked(now)
          .flatMap(stored => repository.save(CoreQuota.observed(locally(stored), limits, reply, now)))
      )
      result.foreach(state => recent.set(Some(state)))
      result
    }

  final class InMemory(persisted: SharedState[Option[CoreQuota.State]], clock: Clock) extends UpstreamQuotaService:
    private val serial: Serial = Serial()
    private val recent = SharedState(Option.empty[CoreQuota.State])

    private def current: CoreQuota.State =
      val stored = persisted.get().getOrElse(CoreQuota.State.fresh(CoreQuota.Time.of(clock)))
      recent
        .get()
        .fold(stored)(local =>
          stored
            .modify(_.recent)
            .setTo(local.recent)
            .modify(_.grants)
            .setTo(local.grants)
            .modify(_.download)
            .setTo(local.download)
        )

    def state(): Either[Problems, CoreQuota.State] =
      serial(Right(current.stored))

    def reserve(
        limits: CoreQuota.Limits,
        purpose: CoreQuota.Purpose
    ): Either[Problems, Either[CoreQuota.Refusal, Duration]] = persisted.joined {
      serial {
        Right(
          CoreQuota
            .reserve(current, limits, purpose, CoreQuota.Time.of(clock))
            .map(grant =>
              recent.set(Some(grant.state))
              persisted.set(Some(grant.state.stored))
              grant.delay
            )
        )
      }
    }

    def observe(limits: CoreQuota.Limits, reply: CoreQuota.Reply): Either[Problems, CoreQuota.State] = persisted.joined {
      serial {
        val next = CoreQuota.observed(current, limits, reply, CoreQuota.Time.of(clock))
        recent.set(Some(next))
        persisted.set(Some(next.stored))
        Right(next)
      }
    }
