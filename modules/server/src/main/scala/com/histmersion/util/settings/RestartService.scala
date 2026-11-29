package com.histmersion
package util.settings
import com.histmersion.util.problem.Problem

import com.histmersion.api.settings.ConfigEdit
import java.util.concurrent.atomic.AtomicInteger
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait RestartService:
  def available: Boolean

  def restart(): Either[Problem, ConfigEdit.Notice]

object RestartService:
  type RestartCount = RestartCount.T
  object RestartCount extends Newtype[Int, Pure]

  val Started: ConfigEdit.Notice = ConfigEdit.Notice(
    "The server is restarting. It is back in a few seconds; this page reconnects by itself."
  )
  val NotHere: Problem =
    Problem.Config.Unavailable(Problem.Config.Capability.Supervisor)

  def apply(stop: Option[() => Unit]): RestartService = Implementation(stop)

  final private class Implementation(stop: Option[() => Unit]) extends RestartService:
    def available: Boolean = stop.isDefined
    def restart(): Either[Problem, ConfigEdit.Notice] = stop.toRight(NotHere).map { s => s(); Started }

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final class InMemory(val available: Boolean) extends RestartService:
    private val asked = AtomicInteger(0)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def restarts: RestartCount = RestartCount(asked.get)
    def restart(): Either[Problem, ConfigEdit.Notice] =
      if !available then Left(NotHere) else { asked.incrementAndGet(); Right(Started) }
