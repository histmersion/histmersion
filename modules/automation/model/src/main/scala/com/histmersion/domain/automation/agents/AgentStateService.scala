package com.histmersion
package domain.automation.agents

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.data.exchange.Bundle
import util.database.SharedState
import util.nonempty.NonEmptyVector

import java.time.Clock

trait AgentStateService:
  def listed: Either[Problems, Vector[Scratch]]
  def found(key: Scratch.Key): Either[Problems, Scratch]
  def put(key: Scratch.Key, value: Scratch.Value): Either[Problems, Scratch]
  def delete(key: Scratch.Key): Either[Problems, Scratch.Key]

object AgentStateService:
  trait Repository:
    def listed(using ReadTx): Either[Problems, Vector[Scratch]]
    def found(key: Scratch.Key)(using ReadTx): Either[Problems, Option[Scratch]]
    def put(written: Scratch)(using WriteTx): Either[Problems, Scratch]
    def delete(key: Scratch.Key)(using WriteTx): Either[Problems, Boolean]

  enum Refused extends Problem derives CanEqual:
    case Missing(key: Scratch.Key)

    def outcome: Outcome = Outcome.NotFound

  private def missing[A](key: Scratch.Key): Either[Problems, A] = Left(NonEmptyVector.one(Refused.Missing(key)))

  def apply(transactor: Transactor, repository: Repository, clock: Clock): AgentStateService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock)
      extends AgentStateService:
    def listed: Either[Problems, Vector[Scratch]] = transactor.read(repository.listed)
    def found(key: Scratch.Key): Either[Problems, Scratch] =
      transactor.read(repository.found(key)).flatMap(_.fold(missing(key))(Right(_)))
    def put(key: Scratch.Key, value: Scratch.Value): Either[Problems, Scratch] =
      transactor.write(repository.put(Scratch(key, value, Bundle.Time.now(clock))))
    def delete(key: Scratch.Key): Either[Problems, Scratch.Key] =
      transactor.write(repository.delete(key)).flatMap(gone => if gone then Right(key) else missing(key))

  final class InMemory(state: SharedState[Map[Scratch.Key, Scratch]], clock: Clock) extends AgentStateService:
    def listed: Either[Problems, Vector[Scratch]] =
      Right(state.get().values.toVector.sortBy(_.key)(using Scratch.Key.listed))
    def found(key: Scratch.Key): Either[Problems, Scratch] = state.get().get(key).fold(missing(key))(Right(_))
    def put(key: Scratch.Key, value: Scratch.Value): Either[Problems, Scratch] = state.atomically {
      val written = Scratch(key, value, Bundle.Time.now(clock))
      val _ = state.updateAndGet(_.updated(key, written))
      Right(written)
    }
    def delete(key: Scratch.Key): Either[Problems, Scratch.Key] = state.atomically {
      if state.get().contains(key) then
        val _ = state.updateAndGet(_ - key)
        Right(key)
      else missing(key)
    }
