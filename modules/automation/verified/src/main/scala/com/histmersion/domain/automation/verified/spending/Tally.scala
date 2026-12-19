package com.histmersion
package domain.automation.verified.spending

import stainless.lang.StaticChecks.*

final case class Tally(cap: BigInt, settled: BigInt, reserved: BigInt)

object Tally:
  private[automation] def same(tally: Tally, other: Tally): Boolean =
    tally.cap == other.cap && tally.settled == other.settled && tally.reserved == other.reserved

  private[automation] def sound(tally: Tally): Boolean =
    tally.cap >= 0 && tally.settled >= 0 && tally.reserved >= 0

  private[automation] def within(tally: Tally): Boolean =
    sound(tally) && tally.settled + tally.reserved <= tally.cap

  private[automation] def admits(tally: Tally, bound: BigInt): Boolean =
    sound(tally) && bound > 0 && tally.settled + tally.reserved + bound <= tally.cap

  private[automation] def settles(tally: Tally, bound: BigInt, actual: BigInt): Boolean =
    sound(tally) && bound >= 0 && bound <= tally.reserved && actual >= 0

  def empty(cap: BigInt): Tally = {
    Tally(cap = if cap >= 0 then cap else BigInt(0), settled = BigInt(0), reserved = BigInt(0))
  }.ensuring(result => within(result) && result.settled == 0 && result.reserved == 0)

  def available(tally: Tally): BigInt = {
    if tally.settled + tally.reserved >= tally.cap then BigInt(0)
    else tally.cap - tally.settled - tally.reserved
  }.ensuring(result =>
    result >= 0 && (!within(tally) || tally.settled + tally.reserved + result == tally.cap) &&
      (result == 0 || tally.settled + tally.reserved + result == tally.cap)
  )

  def reserving(tally: Tally, bound: BigInt): Tally = {
    if admits(tally, bound) then Tally(cap = tally.cap, settled = tally.settled, reserved = tally.reserved + bound)
    else tally
  }.ensuring(result =>
    (!admits(tally, bound) || (within(result) && result.cap == tally.cap && result.settled == tally.settled &&
      result.reserved == tally.reserved + bound && available(result) == available(tally) - bound)) &&
      (admits(tally, bound) || same(tally = result, other = tally))
  )

  def settling(tally: Tally, bound: BigInt, actual: BigInt): Tally = {
    if settles(tally, bound = bound, actual = actual) then
      Tally(cap = tally.cap, settled = tally.settled + actual, reserved = tally.reserved - bound)
    else tally
  }.ensuring(result =>
    (!settles(tally, bound = bound, actual = actual) || (sound(result) && result.cap == tally.cap &&
      result.settled == tally.settled + actual && result.reserved == tally.reserved - bound &&
      (!(within(tally) && actual <= bound) ||
        (within(result) && available(result) == available(tally) + (bound - actual))))) &&
      (settles(tally, bound = bound, actual = actual) || same(tally = result, other = tally))
  )

  def expiring(tally: Tally, aged: BigInt): Tally = {
    if sound(tally) && aged >= 0 && aged <= tally.settled then
      Tally(cap = tally.cap, settled = tally.settled - aged, reserved = tally.reserved)
    else tally
  }.ensuring(result =>
    sound(tally) == sound(result) && (!within(tally) || within(result)) && result.reserved == tally.reserved &&
      result.settled <= tally.settled
  )
