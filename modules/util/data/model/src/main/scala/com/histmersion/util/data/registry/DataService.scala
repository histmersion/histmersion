package com.histmersion
package util.data.registry

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait DataService[Snapshot, Change]:
  def snapshot()(using Granted.SettingsRead): Either[Problems, Snapshot]
  def write(expected: Snapshot, change: Change, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Snapshot]

object DataService:
  final case class DataState[State](owners: State)

  enum Refusal extends Problem:
    case ConcurrentWrite
    def outcome: Outcome = Outcome.Conflict

  def apply[Snapshot, Change, State](
      transactor: Transactor,
      registered: OwnerPort.Registered[Snapshot, Change, State]
  ): DataService[Snapshot, Change] = Implementation(transactor = transactor, port = registered.port)

  final private class Implementation[Snapshot, Change, State](
      transactor: Transactor,
      port: OwnerPort[Snapshot, Change, State]
  ) extends DataService[Snapshot, Change]:
    def snapshot()(using Granted.SettingsRead): Either[Problems, Snapshot] = transactor.snapshot(port.snapshot)

    def write(expected: Snapshot, change: Change, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Snapshot] =
      transactor.write(port.write(expected = expected, change = change, creator = creator))

  final class InMemory[Snapshot, Change, State](
      state: AtomicReference[DataState[State]],
      registered: OwnerPort.Registered[Snapshot, Change, State]
  ) extends DataService[Snapshot, Change]:
    private val port = registered.port

    def snapshot()(using Granted.SettingsRead): Either[Problems, Snapshot] = port.snapshot(state.get().owners)

    def write(expected: Snapshot, change: Change, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Snapshot] =
      val before = state.get()
      port.changed(state = before.owners, expected = expected, change = change, creator = creator).flatMap { next =>
        if state.compareAndSet(before, DataState(next.state)) then Right(next.snapshot)
        else Left(NonEmptyVector.one(Refusal.ConcurrentWrite))
      }
