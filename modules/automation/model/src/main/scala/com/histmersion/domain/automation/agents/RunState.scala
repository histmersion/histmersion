package com.histmersion
package domain.automation.agents

import domain.automation.verified.lifecycle.RunPhase
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum RunState(val phase: RunPhase, val wire: RunState.Wire) derives CanEqual:
  case Queued extends RunState(RunPhase.Queued, RunState.Wire("queued"))
  case Running extends RunState(RunPhase.Running, RunState.Wire("running"))
  case Paused extends RunState(RunPhase.Paused, RunState.Wire("paused"))
  case Waiting extends RunState(RunPhase.Waiting, RunState.Wire("waiting"))
  case Done extends RunState(RunPhase.Done, RunState.Wire("done"))
  case Failed extends RunState(RunPhase.Failed, RunState.Wire("failed"))
  case Cancelled extends RunState(RunPhase.Cancelled, RunState.Wire("cancelled"))

object RunState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def parsed(wire: Wire): Option[RunState] = values.find(_.wire == wire)

  private[agents] def terminal(state: RunState): Boolean = RunPhase.terminal(state.phase)

  private[agents] def allows(from: RunState, to: RunState): Boolean = RunPhase.allows(from = from.phase, to = to.phase)

  def moved(current: RunState, expected: RunState, to: RunState): Option[RunState] =
    Option.when(RunPhase.swaps(current = current.phase, expected = expected.phase, to = to.phase))(to)
