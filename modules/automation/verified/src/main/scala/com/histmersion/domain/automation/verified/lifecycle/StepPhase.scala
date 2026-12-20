package com.histmersion
package domain.automation.verified.lifecycle

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

enum StepPhase:
  case Pending, Done, Failed

object StepPhase:
  def same(one: StepPhase, other: StepPhase): Boolean = {
    rank(one) == rank(other)
  }.ensuring(result => result == (rank(one) == rank(other)))

  private def rank(phase: StepPhase): BigInt = phase match
    case StepPhase.Pending => BigInt(0)
    case StepPhase.Done    => BigInt(1)
    case StepPhase.Failed  => BigInt(2)

  def terminal(phase: StepPhase): Boolean = {
    same(one = phase, other = StepPhase.Done)
  }.ensuring(result => result == (rank(phase) == BigInt(1)))

  def allows(from: StepPhase, to: StepPhase): Boolean = {
    (from, to) match
      case (StepPhase.Pending, StepPhase.Done) | (StepPhase.Pending, StepPhase.Failed) => true
      case (StepPhase.Failed, StepPhase.Pending)                                       => true
      case _                                                                           => false
  }.ensuring(result => !result || !terminal(from) && !same(one = from, other = to))

  def swapped(current: StepPhase, expected: StepPhase, to: StepPhase): Option[StepPhase] = {
    if same(one = current, other = expected) && allows(from = current, to = to) then Some(to)
    else None[StepPhase]()
  }.ensuring(result =>
    result.isDefined == (same(one = current, other = expected) && allows(from = current, to = to)) &&
      (result.isEmpty || same(one = result.get, other = to))
  )

  def swaps(current: StepPhase, expected: StepPhase, to: StepPhase): Boolean = {
    swapped(current = current, expected = expected, to = to).isDefined
  }.ensuring(result => result == (same(one = current, other = expected) && allows(from = current, to = to)))

  def terminalHasNoExit(from: StepPhase, to: StepPhase): Boolean = {
    !(terminal(from) && allows(from = from, to = to))
  }.ensuring(result => result)

  def reachable(phase: StepPhase): Boolean = {
    same(one = phase, other = StepPhase.Pending) || allows(from = StepPhase.Pending, to = phase)
  }.ensuring(result => result)

  def nextAttempt(recorded: BigInt): BigInt = {
    if recorded < 0 then BigInt(1) else recorded + 1
  }.ensuring(result => result >= 1 && result > recorded)

  def mayRetry(attempt: BigInt, maxRetries: BigInt): Boolean = {
    attempt >= 1 && maxRetries >= 0 && attempt <= maxRetries
  }.ensuring(result => !result || attempt + 1 <= maxRetries + 1)
