package com.histmersion
package util.identity

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.math.Ordering.Implicits.infixOrderingOps

trait IdentityExchange:
  def snapshot(since: Option[Record.Time]): Either[Problems, IdentityExchange.State]
  def bury(value: Tombstone)(using Creator): Either[Problems, Unit]
  def revive(uid: Id[Record])(using Creator): Either[Problems, Unit]
  def redirect(value: Alias)(using Creator): Either[Problems, Unit]
  def removeAlias(value: Alias.Removed)(using Creator): Either[Problems, Unit]
  def reviveAlias(name: Alias.Name)(using Creator): Either[Problems, Unit]

object IdentityExchange:
  enum Refused extends Problem derives CanEqual:
    case SelfRedirect
    def outcome: Outcome = Outcome.Conflict

  private def redirectable(value: Alias): Either[Problems, Unit] =
    Either.cond(value.retired != value.current, (), NonEmptyVector.one(Refused.SelfRedirect))

  final case class State(tombstones: Vector[Tombstone], redirects: Vector[Alias], removed: Vector[Alias.Removed])

  object State:
    def empty: State = State(Vector.empty, Vector.empty, Vector.empty)

    def selected(state: State, since: Option[Record.Time]): State = State(
      state.tombstones.filter(value => since.forall(_ < value.deleted)).sortWith((a, b) => a.record.precedes(b.record)),
      state.redirects
        .filter(value => since.forall(_ < value.created))
        .sortWith((a, b) => a.retired.precedes(b.retired)),
      state.removed.filter(value => since.forall(_ < value.deleted)).sortBy(_.name)(using Alias.Name.listed)
    )

  trait Repository:
    def snapshot(since: Option[Record.Time])(using ReadTx): Either[Problems, State]
    def bury(value: Tombstone)(using WriteTx): Either[Problems, Unit]
    def revive(uid: Id[Record])(using WriteTx): Either[Problems, Unit]
    def redirect(value: Alias)(using WriteTx): Either[Problems, Unit]
    def removeAlias(value: Alias.Removed)(using WriteTx): Either[Problems, Unit]
    def reviveAlias(name: Alias.Name)(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository): IdentityExchange = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends IdentityExchange:
    def snapshot(since: Option[Record.Time]): Either[Problems, State] = transactor.read(repository.snapshot(since))
    def bury(value: Tombstone)(using Creator): Either[Problems, Unit] = transactor.write(repository.bury(value))
    def revive(uid: Id[Record])(using Creator): Either[Problems, Unit] = transactor.write(repository.revive(uid))
    def redirect(value: Alias)(using Creator): Either[Problems, Unit] =
      transactor.write(redirectable(value).flatMap(_ => repository.redirect(value)))
    def removeAlias(value: Alias.Removed)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.removeAlias(value))
    def reviveAlias(name: Alias.Name)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.reviveAlias(name))

  final class InMemory(state: SharedState[State]) extends IdentityExchange:
    def snapshot(since: Option[Record.Time]): Either[Problems, State] = Right(State.selected(state.get(), since))
    def bury(value: Tombstone)(using Creator): Either[Problems, Unit] = state.joined {
      val _ = state.updateAndGet(_.modify(_.tombstones).using(rows =>
        val kept = rows.find(_.record == value.record).fold(value)(_.modify(_.deleted).setTo(value.deleted))
        rows.filterNot(_.record == value.record) :+ kept
      ))
      Right(())
    }
    def revive(uid: Id[Record])(using Creator): Either[Problems, Unit] = state.joined {
      val _ = state.updateAndGet(_.modify(_.tombstones).using(_.filterNot(_.record == uid)))
      Right(())
    }
    def redirect(value: Alias)(using Creator): Either[Problems, Unit] = state.joined {
      redirectable(value).map { _ =>
        val _ = state.updateAndGet(
          _.modify(_.redirects).using(rows => if rows.exists(_.retired == value.retired) then rows else rows :+ value)
        )
      }
    }
    def removeAlias(value: Alias.Removed)(using Creator): Either[Problems, Unit] = state.joined {
      val _ = state.updateAndGet(_.modify(_.removed).using(rows =>
        val kept = rows.find(_.name == value.name).fold(value)(old => value.modify(_.origin).setTo(old.origin))
        rows.filterNot(_.name == value.name) :+ kept
      ))
      Right(())
    }
    def reviveAlias(name: Alias.Name)(using Creator): Either[Problems, Unit] = state.joined {
      val _ = state.updateAndGet(_.modify(_.removed).using(_.filterNot(_.name == name)))
      Right(())
    }
