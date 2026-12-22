package com.histmersion
package domain.automation.verified.managers

import stainless.lang.decreases
import stainless.lang.StaticChecks.*

object Backoff:
  private def atLeast(floor: BigInt, value: BigInt): BigInt = if value >= floor then value else floor

  private def atMost(ceiling: BigInt, value: BigInt): BigInt = if value <= ceiling then value else ceiling

  def exponent(failures: BigInt): BigInt = {
    atMost(ceiling = BigInt(30), value = atLeast(floor = BigInt(0), value = failures - 1))
  }.ensuring(result =>
    result >= 0 && result <= 30 && (failures < 1 || failures > 30 || result == failures - 1) &&
      (failures > 1 || result == 0)
  )

  private[managers] def scaled(base: BigInt, exponent: BigInt): BigInt = {
    require(exponent >= 0)
    decreases(exponent)
    if exponent == 0 then base else 2 * scaled(base = base, exponent = exponent - 1)
  }.ensuring(result => base < 0 || result >= base && result >= 0)

  def delay(base: BigInt, cap: BigInt, failures: BigInt): BigInt = {
    atLeast(
      floor = BigInt(1),
      value = atMost(ceiling = cap, value = scaled(base = base, exponent = exponent(failures)))
    )
  }.ensuring(result =>
    result >= 1 && result <= atLeast(floor = BigInt(1), value = cap) && (base < 1 || base > cap || result >= base)
  )

  def stops(failures: BigInt, maxFailures: BigInt): Boolean = {
    failures >= atLeast(floor = BigInt(1), value = maxFailures)
  }.ensuring(result => result == (failures >= atLeast(floor = BigInt(1), value = maxFailures)))

  def growsWithFailures(base: BigInt, cap: BigInt, failures: BigInt): Boolean = {
    val now = exponent(failures)
    val next = exponent(failures + 1)
    assert(next == now || next == now + 1)
    assert(next == now || scaled(base = base, exponent = next) == 2 * scaled(base = base, exponent = now))
    base < 0 ||
    delay(base = base, cap = cap, failures = failures) <= delay(base = base, cap = cap, failures = failures + 1)
  }.ensuring(result => result)

  def stopsAtTheLimit(maxFailures: BigInt): Boolean = {
    val limit = atLeast(floor = BigInt(1), value = maxFailures)
    stops(failures = limit, maxFailures = maxFailures) && !stops(failures = limit - 1, maxFailures = maxFailures)
  }.ensuring(result => result)

  def stopsOnceStopped(failures: BigInt, maxFailures: BigInt): Boolean = {
    !stops(failures = failures, maxFailures = maxFailures) || stops(failures = failures + 1, maxFailures = maxFailures)
  }.ensuring(result => result)
