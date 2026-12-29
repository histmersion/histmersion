package com.histmersion
package domain.automation.agents

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability
import scala.util.control.NonFatal

trait RunSupervisor extends SharedCapability:
  def start()(using Scope): Either[Problems, Unit]
  def lease: Option[Lease]
  def awaken(): Unit
  def quiesced[A](work: => Either[Problems, A]): Either[Problems, A]
  def close(): Either[Problems, Unit]

object RunSupervisor:
  enum Enabled derives CanEqual:
    case On, Off

  final case class Settings(
      enabled: Enabled,
      ttl: Lease.Ttl,
      grace: Lease.Keeper.Grace,
      every: Duration,
      width: Engine.Width,
      retention: Option[RunRetention] = None
  ):
    private[agents] def patience: Duration = Lease.Keeper.Grace.duration(grace).plus(every).plus(every)

  trait Owners:
    def fresh: Lease.Owner

  enum Refused extends Problem derives CanEqual:
    case AlreadyStarted, Stopped, TimedOut
    case Faulted(fault: Fault)
    def outcome: Outcome = Outcome.Unavailable

  type Fault = Fault.T
  object Fault extends Newtype[String, Pure]:
    def of(failure: Throwable): Fault = carry(failure.toString)

  def contained[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch case NonFatal(failure) => Left(NonEmptyVector.one(Refused.Faulted(Fault.of(failure))))
