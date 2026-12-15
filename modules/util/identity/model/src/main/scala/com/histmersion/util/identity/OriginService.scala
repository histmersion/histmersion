package com.histmersion
package util.identity

import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector

trait OriginService:
  def here(): Either[Problems, Origin]
  def label(expected: Option[Origin.Label], label: Option[Origin.Label])(using
      Granted.SettingsWrite
  ): Either[Problems, Origin]

object OriginService:
  def apply(transactor: Transactor, repository: Origin.Repository): OriginService =
    Implementation(transactor = transactor, repository = repository)

  private def set(found: Option[Origin]): Either[Problems, Origin] =
    found.toRight(NonEmptyVector.one(Origin.Problem.Unset))

  final private class Implementation(transactor: Transactor, repository: Origin.Repository) extends OriginService:
    def here(): Either[Problems, Origin] = transactor.read(repository.here()).flatMap(set)
    def label(expected: Option[Origin.Label], label: Option[Origin.Label])(using
        Granted.SettingsWrite
    ): Either[Problems, Origin] =
      transactor
        .write(repository.label(expected = expected, label = label))
        .flatMap(_.toRight(NonEmptyVector.one(Origin.Problem.ConcurrentLabel)))

  final class InMemory(current: SharedState[Option[Origin]]) extends OriginService:
    def this(origin: Option[Origin]) = this(SharedState(origin))
    def here(): Either[Problems, Origin] = set(current.get())
    def label(expected: Option[Origin.Label], label: Option[Origin.Label])(using
        Granted.SettingsWrite
    ): Either[Problems, Origin] = current.joined {
      val before = current.get()
      before match
        case Some(found) if found.label == expected =>
          val changed = Origin(found.id, label, found.created)
          if current.compareAndSet(before = before, after = Some(changed)) then Right(changed)
          else Left(NonEmptyVector.one(Origin.Problem.ConcurrentLabel))
        case _ => Left(NonEmptyVector.one(Origin.Problem.ConcurrentLabel))
    }
