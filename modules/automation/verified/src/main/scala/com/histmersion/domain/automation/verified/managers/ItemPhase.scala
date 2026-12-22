package com.histmersion
package domain.automation.verified.managers

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

enum ItemPhase:
  case Pending, Held, Active, Done, Stopped, Failed, Cancelled

object ItemPhase:
  private def rank(phase: ItemPhase): BigInt = phase match
    case ItemPhase.Pending   => BigInt(0)
    case ItemPhase.Held      => BigInt(1)
    case ItemPhase.Active    => BigInt(2)
    case ItemPhase.Done      => BigInt(3)
    case ItemPhase.Stopped   => BigInt(4)
    case ItemPhase.Failed    => BigInt(5)
    case ItemPhase.Cancelled => BigInt(6)

  def same(one: ItemPhase, other: ItemPhase): Boolean = {
    rank(one) == rank(other)
  }.ensuring(result => result == (rank(one) == rank(other)))

  def terminal(phase: ItemPhase): Boolean = {
    phase match
      case ItemPhase.Done | ItemPhase.Stopped | ItemPhase.Failed | ItemPhase.Cancelled => true
      case ItemPhase.Pending | ItemPhase.Held | ItemPhase.Active                       => false
  }.ensuring(result => result == (rank(phase) >= BigInt(3)))

  def allows(from: ItemPhase, to: ItemPhase): Boolean = {
    (from, to) match
      case (ItemPhase.Pending, ItemPhase.Active) | (ItemPhase.Pending, ItemPhase.Held) |
          (ItemPhase.Pending, ItemPhase.Done) | (ItemPhase.Pending, ItemPhase.Stopped) |
          (ItemPhase.Pending, ItemPhase.Cancelled) =>
        true
      case (ItemPhase.Held, ItemPhase.Pending) | (ItemPhase.Held, ItemPhase.Done) |
          (ItemPhase.Held, ItemPhase.Stopped) | (ItemPhase.Held, ItemPhase.Cancelled) =>
        true
      case (ItemPhase.Active, ItemPhase.Pending) | (ItemPhase.Active, ItemPhase.Held) |
          (ItemPhase.Active, ItemPhase.Done) | (ItemPhase.Active, ItemPhase.Stopped) |
          (ItemPhase.Active, ItemPhase.Failed) | (ItemPhase.Active, ItemPhase.Cancelled) =>
        true
      case _ => false
  }.ensuring(result => !result || !terminal(from) && !same(one = from, other = to))

  def reopens(from: ItemPhase, to: ItemPhase): Boolean = {
    terminal(from) && same(one = to, other = ItemPhase.Pending)
  }.ensuring(result => result == (terminal(from) && same(one = to, other = ItemPhase.Pending)))

  def moves(from: ItemPhase, to: ItemPhase, reopen: Boolean): Boolean = {
    if reopen then reopens(from = from, to = to) else allows(from = from, to = to)
  }.ensuring(result =>
    (!result || !terminal(from) || reopen && same(one = to, other = ItemPhase.Pending)) &&
      (!result || reopen || !terminal(from))
  )

  def swapped(current: ItemPhase, expected: ItemPhase, to: ItemPhase, reopen: Boolean): Option[ItemPhase] = {
    if same(one = current, other = expected) && moves(from = current, to = to, reopen = reopen) then Some(to)
    else None[ItemPhase]()
  }.ensuring(result =>
    result.isDefined == (same(one = current, other = expected) && moves(from = current, to = to, reopen = reopen)) &&
      (result.isEmpty || same(one = result.get, other = to))
  )

  def swaps(current: ItemPhase, expected: ItemPhase, to: ItemPhase, reopen: Boolean): Boolean = {
    swapped(current = current, expected = expected, to = to, reopen = reopen).isDefined
  }.ensuring(result =>
    result == (same(one = current, other = expected) && moves(from = current, to = to, reopen = reopen))
  )

  def dispatchable(phase: ItemPhase, due: Boolean, managerActive: Boolean, held: Boolean): Boolean = {
    same(one = phase, other = ItemPhase.Pending) && due && managerActive && !held
  }.ensuring(result => !result || same(one = phase, other = ItemPhase.Pending) && due && managerActive && !held)

  def terminalHasNoExit(from: ItemPhase, to: ItemPhase): Boolean = {
    !(terminal(from) && allows(from = from, to = to))
  }.ensuring(result => result)

  def reopenOnlyToPending(from: ItemPhase, to: ItemPhase): Boolean = {
    !(terminal(from) && moves(from = from, to = to, reopen = true)) || same(one = to, other = ItemPhase.Pending)
  }.ensuring(result => result)

  def neverDispatchedUnlessPending(phase: ItemPhase, due: Boolean, managerActive: Boolean, held: Boolean): Boolean = {
    !dispatchable(phase = phase, due = due, managerActive = managerActive, held = held) ||
    same(one = phase, other = ItemPhase.Pending)
  }.ensuring(result => result)

  def heldNeverDispatches(phase: ItemPhase, due: Boolean, managerActive: Boolean): Boolean = {
    !dispatchable(phase = phase, due = due, managerActive = managerActive, held = true) &&
    !dispatchable(phase = ItemPhase.Held, due = due, managerActive = managerActive, held = false)
  }.ensuring(result => result)

  def pausedNeverDispatches(phase: ItemPhase, due: Boolean, held: Boolean): Boolean = {
    !dispatchable(phase = phase, due = due, managerActive = false, held = held)
  }.ensuring(result => result)
