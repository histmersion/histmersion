package com.histmersion
package domain.library.verified.backlog

import stainless.lang.StaticChecks.*

object BacklogCaps:
  private def atLeastNone(value: BigInt): BigInt = if value >= 0 then value else BigInt(0)

  private def least(one: BigInt, other: BigInt): BigInt = if one <= other then one else other

  def sweepAllowance(
      own: BigInt,
      ownBacklog: BigInt,
      shared: Boolean,
      sharedAllowance: BigInt,
      allBacklog: BigInt
  ): BigInt = {
    val mine = own - atLeastNone(ownBacklog)
    val left = if shared then least(one = mine, other = sharedAllowance - atLeastNone(allBacklog)) else mine
    atLeastNone(left)
  }.ensuring(result =>
    result >= 0 && result <= atLeastNone(own - atLeastNone(ownBacklog)) &&
      (!shared || result <= atLeastNone(sharedAllowance - atLeastNone(allBacklog))) &&
      (result == 0 || result == own - atLeastNone(ownBacklog) ||
        shared && result == sharedAllowance - atLeastNone(allBacklog))
  )

  def backlogFirst(
      own: BigInt,
      ownBacklog: BigInt,
      shared: Boolean,
      sharedAllowance: BigInt,
      allBacklog: BigInt
  ): Boolean = {
    val allowance = sweepAllowance(
      own = own,
      ownBacklog = ownBacklog,
      shared = shared,
      sharedAllowance = sharedAllowance,
      allBacklog = allBacklog
    )
    allowance + atLeastNone(ownBacklog) <= atLeastNone(own) || allowance == 0
  }.ensuring(result => result)

  def admits(taken: BigInt, most: BigInt, ownLeft: BigInt, shared: Boolean, sharedLeft: BigInt): Boolean = {
    taken < most && ownLeft > 0 && (!shared || sharedLeft > 0)
  }.ensuring(result => !result || taken + 1 <= most && ownLeft - 1 >= 0 && (!shared || sharedLeft - 1 >= 0))

  def pausedDrainsNothing(taken: BigInt, most: BigInt, shared: Boolean, sharedLeft: BigInt): Boolean = {
    !admits(taken = taken, most = most, ownLeft = BigInt(0), shared = shared, sharedLeft = sharedLeft)
  }.ensuring(result => result)

  def sharedSpentDrainsNothing(taken: BigInt, most: BigInt, ownLeft: BigInt): Boolean = {
    !admits(taken = taken, most = most, ownLeft = ownLeft, shared = true, sharedLeft = BigInt(0))
  }.ensuring(result => result)

  def tickFullDrainsNothing(most: BigInt, ownLeft: BigInt, shared: Boolean, sharedLeft: BigInt): Boolean = {
    !admits(taken = most, most = most, ownLeft = ownLeft, shared = shared, sharedLeft = sharedLeft)
  }.ensuring(result => result)
