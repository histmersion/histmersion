package com.histmersion.util.jobs.verified

import stainless.collection.{Cons, List}
import stainless.lang.{decreases, None, Option, Some}
import stainless.lang.StaticChecks.*

sealed abstract class Stage

object Stage:
  case object Queued extends Stage
  case object Running extends Stage
  case object Paused extends Stage
  case object Done extends Stage
  case object Failed extends Stage
  case object Cancelled extends Stage

  def same(one: Stage, other: Stage): Boolean = {
    (one, other) match
      case (Queued, Queued) | (Running, Running) | (Paused, Paused) => true
      case (Done, Done) | (Failed, Failed) | (Cancelled, Cancelled) => true
      case _                                                        => false
  }.ensuring(equal => equal == (rank(one) == rank(other)))

  private def rank(stage: Stage): BigInt =
    stage match
      case Queued    => BigInt(0)
      case Running   => BigInt(1)
      case Paused    => BigInt(2)
      case Done      => BigInt(3)
      case Failed    => BigInt(4)
      case Cancelled => BigInt(5)

  def isTerminal(stage: Stage): Boolean = {
    stage match
      case Done | Failed | Cancelled => true
      case Queued | Running | Paused => false
  }.ensuring(terminal =>
    terminal == (same(one = stage, other = Done) || same(one = stage, other = Failed) ||
      same(one = stage, other = Cancelled))
  )

  def allows(from: Stage, to: Stage): Boolean = {
    (from, to) match
      case (Queued, Running) | (Queued, Failed) | (Queued, Cancelled)     => true
      case (Running, Done) | (Running, Failed) | (Running, Paused)        => true
      case (Running, Cancelled) | (Paused, Running) | (Paused, Cancelled) => true
      case _                                                              => false
  }.ensuring(allowed => !allowed || !isTerminal(from) && !same(one = from, other = to))

  def transition(from: Stage, to: Stage): Option[Stage] = {
    if allows(from = from, to = to) then Some(to) else None[Stage]()
  }.ensuring(result =>
    result.isDefined == allows(from = from, to = to) && (result.isEmpty || same(one = result.get, other = to))
  )

  def swapped(current: Stage, expected: Stage, to: Stage): Option[Stage] = {
    if same(one = current, other = expected) then transition(from = expected, to = to) else None[Stage]()
  }.ensuring(result =>
    result.isEmpty || same(one = current, other = expected) && allows(from = current, to = result.get)
  )

  def swaps(current: Stage, expected: Stage, to: Stage): Boolean = {
    swapped(current = current, expected = expected, to = to).isDefined
  }.ensuring(swapping => swapping == (same(one = current, other = expected) && allows(from = expected, to = to)))

  def terminalHasNoExit(from: Stage, to: Stage): Boolean = {
    !(isTerminal(from) && allows(from = from, to = to))
  }.ensuring(holds => holds)

  private def isPath(stages: List[Stage]): Boolean =
    decreases(stages.size)
    stages match
      case Cons(first, rest) =>
        rest match
          case Cons(second, _) => allows(from = first, to = second) && isPath(rest)
          case _               => true
      case _ => false

  def pathFromQueued(stage: Stage): List[Stage] = {
    stage match
      case Queued    => List(Queued)
      case Running   => List(Queued, Running)
      case Paused    => List(Queued, Running, Paused)
      case Done      => List(Queued, Running, Done)
      case Failed    => List(Queued, Failed)
      case Cancelled => List(Queued, Cancelled)
  }.ensuring(path => isPath(path) && same(one = path.head, other = Queued) && same(one = path.last, other = stage))
