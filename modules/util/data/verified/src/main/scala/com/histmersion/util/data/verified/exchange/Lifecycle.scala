package com.histmersion
package util.data.verified.exchange

import stainless.collection.List
import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

sealed abstract class Lifecycle

object Lifecycle:
  case object Running extends Lifecycle
  case object Done extends Lifecycle
  case object Failed extends Lifecycle
  case object Interrupted extends Lifecycle

  def same(one: Lifecycle, other: Lifecycle): Boolean = {
    (one, other) match
      case (Running, Running) | (Done, Done) | (Failed, Failed) | (Interrupted, Interrupted) => true
      case _                                                                                 => false
  }.ensuring(result => result == (rank(one) == rank(other)))

  private def rank(state: Lifecycle): BigInt = state match
    case Running     => BigInt(0)
    case Done        => BigInt(1)
    case Failed      => BigInt(2)
    case Interrupted => BigInt(3)

  def terminal(state: Lifecycle): Boolean = {
    !same(one = state, other = Running)
  }.ensuring(result =>
    result == (same(one = state, other = Done) || same(one = state, other = Failed) ||
      same(one = state, other = Interrupted))
  )

  def allows(from: Lifecycle, to: Lifecycle): Boolean = {
    same(one = from, other = Running) && terminal(to)
  }.ensuring(result => !result || !terminal(from) && !same(one = from, other = to))

  def swapped(current: Lifecycle, expected: Lifecycle, to: Lifecycle): Option[Lifecycle] = {
    if same(one = current, other = expected) && allows(from = current, to = to) then Some(to)
    else None[Lifecycle]()
  }.ensuring(result =>
    result.isDefined == (same(one = current, other = expected) && allows(from = current, to = to)) &&
      (result.isEmpty || same(one = result.get, other = to))
  )

  def terminalHasNoExit(from: Lifecycle, to: Lifecycle): Boolean = {
    !(terminal(from) && allows(from = from, to = to))
  }.ensuring(result => result)

  def swaps(current: Lifecycle, expected: Lifecycle, to: Lifecycle): Boolean = {
    swapped(current = current, expected = expected, to = to).isDefined
  }.ensuring(result => result == (same(one = current, other = expected) && allows(from = current, to = to)))

  def pathFromRunning(state: Lifecycle): List[Lifecycle] = {
    if same(one = state, other = Running) then List(Running)
    else List(Running, state)
  }.ensuring(path =>
    same(one = path.head, other = Running) && same(one = path.last, other = state) &&
      (path.size == BigInt(1) || path.size == BigInt(2) && allows(from = path.head, to = path.last))
  )
