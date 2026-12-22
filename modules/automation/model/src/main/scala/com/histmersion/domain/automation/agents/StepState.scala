package com.histmersion
package domain.automation.agents

import domain.automation.verified.lifecycle.StepPhase
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum StepState(val phase: StepPhase) derives CanEqual:
  case Pending extends StepState(StepPhase.Pending)
  case Done extends StepState(StepPhase.Done)
  case Failed extends StepState(StepPhase.Failed)

object StepState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def wire(state: StepState): Option[Wire] = state match
    case StepState.Done    => Some(Wire("done"))
    case StepState.Failed  => Some(Wire("failed"))
    case StepState.Pending => None

  def parsed(wire: Wire): Option[StepState] = values.find(state => StepState.wire(state).contains(wire))

  private[agents] def allows(from: StepState, to: StepState): Boolean =
    StepPhase.allows(from = from.phase, to = to.phase)

  def moved(current: StepState, expected: StepState, to: StepState): Option[StepState] =
    Option.when(StepPhase.swaps(current = current.phase, expected = expected.phase, to = to.phase))(to)

  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]:
    def none: Attempt = Attempt(0)
    def next(recorded: Attempt): Attempt = carry(StepPhase.nextAttempt(BigInt(unwrap(recorded))).toInt)
    private[agents] def retries(attempt: Attempt, maxRetries: MaxRetries): Boolean =
      StepPhase.mayRetry(attempt = BigInt(unwrap(attempt)), maxRetries = BigInt(MaxRetries.count(maxRetries)))
    private[agents] def modelCallAllowed(attempt: Attempt, recorded: Attempt, maxRetries: MaxRetries): Boolean =
      StepPhase.mayRetry(
        attempt = BigInt(unwrap(attempt)) - BigInt(unwrap(recorded)),
        maxRetries = BigInt(MaxRetries.count(maxRetries).max(0)) + 9
      )
    given Ordering[Attempt] = Ordering.by(unwrap)

  type MaxRetries = MaxRetries.T
  object MaxRetries extends Newtype[Int, Pure]:
    private[agents] def count(retries: MaxRetries): Int = unwrap(retries)
