package com.histmersion
package domain.automation.verified.lifecycle

import stainless.lang.StaticChecks.*

enum ApprovalPhase:
  case Open, Approved, Rejected, Failed

object ApprovalPhase:
  private def rank(phase: ApprovalPhase): BigInt = phase match
    case ApprovalPhase.Open     => BigInt(0)
    case ApprovalPhase.Approved => BigInt(1)
    case ApprovalPhase.Rejected => BigInt(2)
    case ApprovalPhase.Failed   => BigInt(3)

  def same(one: ApprovalPhase, other: ApprovalPhase): Boolean = {
    rank(one) == rank(other)
  }.ensuring(result => result == (rank(one) == rank(other)))

  def terminal(phase: ApprovalPhase): Boolean = {
    !same(one = phase, other = ApprovalPhase.Open)
  }.ensuring(result => result == (rank(phase) > BigInt(0)))

  def allows(from: ApprovalPhase, to: ApprovalPhase): Boolean = {
    !terminal(from) && terminal(to)
  }.ensuring(result => result == (!terminal(from) && terminal(to)))

  def settles(current: ApprovalPhase, approved: Boolean, succeeded: Boolean): ApprovalPhase = {
    if terminal(current) then current
    else if !approved then ApprovalPhase.Rejected
    else if succeeded then ApprovalPhase.Approved
    else ApprovalPhase.Failed
  }.ensuring(result =>
    terminal(result) && (terminal(current) || allows(from = current, to = result)) &&
      (!terminal(current) || same(one = result, other = current)) &&
      (terminal(current) || !approved || succeeded || same(one = result, other = ApprovalPhase.Failed))
  )

  def manualGate(manual: Boolean, authority: Boolean, checked: Boolean): Boolean = {
    !manual && authority && checked
  }.ensuring(result => !result || !manual && authority && checked)

  def cannotSettleTwice(approved: Boolean, succeeded: Boolean, again: Boolean, secondSucceeded: Boolean): Boolean = {
    val first = settles(current = ApprovalPhase.Open, approved = approved, succeeded = succeeded)
    same(one = settles(current = first, approved = again, succeeded = secondSucceeded), other = first)
  }.ensuring(result => result)
