package com.histmersion
package domain.automation.models

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import util.database.SharedState

trait ModelCooldownService:
  def cool(cooldown: ModelCooldown): Either[Problems, Unit]
  def cooling(now: Spend.At): Either[Problems, Vector[ModelCooldown]]
  def lift(cooldown: ModelCooldown): Either[Problems, Unit]

object ModelCooldownService:
  trait Repository:
    def cooled(cooldown: ModelCooldown)(using WriteTx): Either[Problems, Unit]
    def cooling(now: Spend.At)(using ReadTx): Either[Problems, Vector[ModelCooldown]]
    def lifted(cooldown: ModelCooldown)(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository): ModelCooldownService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends ModelCooldownService:
    def cool(cooldown: ModelCooldown): Either[Problems, Unit] = transactor.write(repository.cooled(cooldown))

    def cooling(now: Spend.At): Either[Problems, Vector[ModelCooldown]] = transactor.read(repository.cooling(now))

    def lift(cooldown: ModelCooldown): Either[Problems, Unit] = transactor.write(repository.lifted(cooldown))

  final class InMemory(state: SharedState[Map[ModelRef, ModelCooldown]]) extends ModelCooldownService:
    def cool(cooldown: ModelCooldown): Either[Problems, Unit] = state.atomically {
      val _ = state.updateAndGet(cooldowns =>
        cooldowns.updated(
          cooldown.model,
          cooldowns.get(cooldown.model).fold(cooldown)(kept => ModelCooldown.newer(kept = kept, offered = cooldown))
        )
      )
      Right(())
    }

    def cooling(now: Spend.At): Either[Problems, Vector[ModelCooldown]] =
      Right(ModelCooldown.resting(state.get().values, now))

    def lift(cooldown: ModelCooldown): Either[Problems, Unit] = state.atomically {
      val _ = state.updateAndGet(cooldowns =>
        if cooldowns.get(cooldown.model).contains(cooldown) then cooldowns.removed(cooldown.model) else cooldowns
      )
      Right(())
    }
