package com.histmersion
package domain.automation.verified.lifecycle

import stainless.collection.{Cons, List}
import stainless.lang.{decreases, None, Option, Some}
import stainless.lang.StaticChecks.*

enum RunPhase:
  case Queued, Running, Paused, Waiting, Done, Failed, Cancelled

object RunPhase:
  def same(one: RunPhase, other: RunPhase): Boolean = {
    rank(one) == rank(other)
  }.ensuring(result => result == (rank(one) == rank(other)))

  private def rank(phase: RunPhase): BigInt = phase match
    case RunPhase.Queued    => BigInt(0)
    case RunPhase.Running   => BigInt(1)
    case RunPhase.Paused    => BigInt(2)
    case RunPhase.Waiting   => BigInt(3)
    case RunPhase.Done      => BigInt(4)
    case RunPhase.Failed    => BigInt(5)
    case RunPhase.Cancelled => BigInt(6)

  def terminal(phase: RunPhase): Boolean = {
    phase match
      case RunPhase.Done | RunPhase.Failed | RunPhase.Cancelled                    => true
      case RunPhase.Queued | RunPhase.Running | RunPhase.Paused | RunPhase.Waiting => false
  }.ensuring(result => result == (rank(phase) >= BigInt(4)))

  def allows(from: RunPhase, to: RunPhase): Boolean = {
    (from, to) match
      case (RunPhase.Queued, RunPhase.Running) | (RunPhase.Queued, RunPhase.Cancelled) |
          (RunPhase.Queued, RunPhase.Paused) =>
        true
      case (RunPhase.Running, RunPhase.Done) | (RunPhase.Running, RunPhase.Failed) |
          (RunPhase.Running, RunPhase.Paused) | (RunPhase.Running, RunPhase.Cancelled) |
          (RunPhase.Running, RunPhase.Waiting) =>
        true
      case (RunPhase.Paused, RunPhase.Queued) | (RunPhase.Paused, RunPhase.Cancelled)   => true
      case (RunPhase.Waiting, RunPhase.Queued) | (RunPhase.Waiting, RunPhase.Cancelled) => true
      case _                                                                            => false
  }.ensuring(result => !result || !terminal(from) && !same(one = from, other = to))

  def swapped(current: RunPhase, expected: RunPhase, to: RunPhase): Option[RunPhase] = {
    if same(one = current, other = expected) && allows(from = current, to = to) then Some(to)
    else None[RunPhase]()
  }.ensuring(result =>
    result.isDefined == (same(one = current, other = expected) && allows(from = current, to = to)) &&
      (result.isEmpty || same(one = result.get, other = to))
  )

  def swaps(current: RunPhase, expected: RunPhase, to: RunPhase): Boolean = {
    swapped(current = current, expected = expected, to = to).isDefined
  }.ensuring(result => result == (same(one = current, other = expected) && allows(from = current, to = to)))

  def terminalHasNoExit(from: RunPhase, to: RunPhase): Boolean = {
    !(terminal(from) && allows(from = from, to = to))
  }.ensuring(result => result)

  def cancellable(phase: RunPhase): Boolean = {
    !terminal(phase) && !same(one = phase, other = RunPhase.Cancelled)
  }.ensuring(result => result == allows(from = phase, to = RunPhase.Cancelled))

  def pathFromQueued(phase: RunPhase): List[RunPhase] = {
    phase match
      case RunPhase.Queued                                         => List(RunPhase.Queued)
      case RunPhase.Running | RunPhase.Paused | RunPhase.Cancelled => List(RunPhase.Queued, phase)
      case RunPhase.Waiting | RunPhase.Done | RunPhase.Failed      =>
        List(RunPhase.Queued, RunPhase.Running, phase)
  }.ensuring(path =>
    path.nonEmpty && same(one = path.head, other = RunPhase.Queued) && same(one = path.last, other = phase) &&
      walks(path)
  )

  private[lifecycle] def walks(path: List[RunPhase]): Boolean = {
    decreases(path.size)
    path match
      case Cons(first, rest @ Cons(second, _)) => allows(from = first, to = second) && walks(rest)
      case _                                   => true
  }
