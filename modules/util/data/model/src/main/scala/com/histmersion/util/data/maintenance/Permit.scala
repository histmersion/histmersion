package com.histmersion
package util.data.maintenance

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

final class Permit extends SharedCapability:
  private val current = AtomicReference(Option.empty[Permit.Operation])

  def active: Option[Permit.Operation] = current.get()

  def reserve(operation: Permit.Operation): Either[Problems, Permit.Reserved] =
    if current.compareAndSet(None, Some(operation)) then Right(Permit.Reserved(this))
    else Left(NonEmptyVector.one(Permit.Refused.Busy))

  def apply[A](operation: Permit.Operation)(work: => Either[Problems, A]): Either[Problems, A] =
    reserve(operation).flatMap(_.run(work))

object Permit:
  enum Operation derives CanEqual:
    case Backup, Restore, Vacuum, Reindex, Bundle

  enum Refused extends Problem derives CanEqual:
    case Busy, Reused
    def outcome: Outcome = this match
      case Busy   => Outcome.Unavailable
      case Reused => Outcome.Conflict

  final class Reserved private[Permit] (permit: Permit) extends SharedCapability:
    private val used = AtomicBoolean(false)

    def cancel(): Unit =
      if used.compareAndSet(false, true) then permit.current.set(None)

    def run[A](work: => Either[Problems, A]): Either[Problems, A] =
      if !used.compareAndSet(false, true) then Left(NonEmptyVector.one(Refused.Reused))
      else
        try work
        finally permit.current.set(None)
