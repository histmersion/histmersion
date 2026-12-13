package com.histmersion
package util.data.registry

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

trait OwnerPort[Snapshot, Change, State]:
  def owners: NonEmptyVector[Contribution.Owner]
  def snapshot(using ReadTx): Either[Problems, Snapshot]
  def write(expected: Snapshot, change: Change, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Snapshot]
  def snapshot(state: State): Either[Problems, Snapshot]
  def changed(state: State, expected: Snapshot, change: Change, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, OwnerPort.Changed[Snapshot, State]]

object OwnerPort:
  final case class Changed[Snapshot, State](snapshot: Snapshot, state: State)

  trait Component:
    type Snapshot
    type Change
    type State
    def port: OwnerPort[Snapshot, Change, State]

  def component[A, B, C](value: OwnerPort[A, B, C]): Component {
    type Snapshot = A
    type Change = B
    type State = C
  } = new Component:
    type Snapshot = A
    type Change = B
    type State = C
    def port: OwnerPort[A, B, C] = value

  enum Conflict derives CanEqual:
    case DuplicateOwner(owner: Contribution.Owner)
    case UnknownOwner(owner: Contribution.Owner)
    case MissingOwner(owner: Contribution.Owner)
    case OwnerOrder(expected: Vector[Contribution.Owner], actual: Vector[Contribution.Owner])

  final class Registered[Snapshot, Change, State] private[OwnerPort] (
      val registry: Registry,
      val port: OwnerPort[Snapshot, Change, State]
  )

  def registered[Snapshot, Change, State](
      registry: Registry,
      port: OwnerPort[Snapshot, Change, State]
  ): Either[Conflict, Registered[Snapshot, Change, State]] =
    val actual = port.owners.toVector
    val expected = registry.owners
    for
      _ <- actual.find(owner => actual.count(_ == owner) > 1).map(Conflict.DuplicateOwner(_)).toLeft(())
      _ <- actual.find(owner => !expected.contains(owner)).map(Conflict.UnknownOwner(_)).toLeft(())
      _ <- expected.find(owner => !actual.contains(owner)).map(Conflict.MissingOwner(_)).toLeft(())
      _ <- Either.cond(actual == expected, (), Conflict.OwnerOrder(expected = expected, actual = actual))
    yield new Registered(registry = registry, port = port)

  def together[A, B, C, D, S, T](
      first: OwnerPort[A, C, S],
      second: OwnerPort[B, D, T]
  ): OwnerPort[(A, B), (C, D), (S, T)] = new OwnerPort[(A, B), (C, D), (S, T)]:
    def owners: NonEmptyVector[Contribution.Owner] = first.owners.concat(second.owners)

    def snapshot(using ReadTx): Either[Problems, (A, B)] =
      for
        a <- first.snapshot
        b <- second.snapshot
      yield (a, b)

    def write(expected: (A, B), change: (C, D), creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, (A, B)] =
      for
        a <- first.write(expected = expected._1, change = change._1, creator = creator)
        b <- second.write(expected = expected._2, change = change._2, creator = creator)
      yield (a, b)

    def snapshot(state: (S, T)): Either[Problems, (A, B)] =
      for
        a <- first.snapshot(state._1)
        b <- second.snapshot(state._2)
      yield (a, b)

    def changed(state: (S, T), expected: (A, B), change: (C, D), creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Changed[(A, B), (S, T)]] =
      for
        a <- first.changed(state = state._1, expected = expected._1, change = change._1, creator = creator)
        b <- second.changed(state = state._2, expected = expected._2, change = change._2, creator = creator)
      yield Changed(snapshot = (a.snapshot, b.snapshot), state = (a.state, b.state))
