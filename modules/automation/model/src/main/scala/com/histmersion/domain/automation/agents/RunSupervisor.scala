package com.histmersion
package domain.automation.agents

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.runtime.Scope

import java.time.Duration

import scala.caps.SharedCapability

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
    def outcome: Outcome = Outcome.Unavailable
