package com.histmersion
package domain.automation.verified.autopilot

import stainless.lang.StaticChecks.*

object AutoDecision:
  private def atLeast(floor: BigInt, value: BigInt): BigInt = if value >= floor then value else floor

  private def atMost(ceiling: BigInt, value: BigInt): BigInt = if value <= ceiling then value else ceiling

  def scaledCap(
      base: BigInt,
      backlog: BigInt,
      shareNumerator: BigInt,
      shareDenominator: BigInt,
      ceiling: BigInt
  ): BigInt = {
    if base <= 0 then BigInt(0)
    else if shareNumerator <= 0 || shareDenominator <= 0 then base
    else
      val scaled =
        (atLeast(floor = BigInt(0), value = backlog) * shareNumerator + shareDenominator - 1) / shareDenominator
      atMost(ceiling = atLeast(floor = BigInt(0), value = ceiling), value = atLeast(floor = base, value = scaled))
  }.ensuring(result =>
    result >= 0 && (base > 0 || result == 0) &&
      (base <= 0 || shareNumerator <= 0 || shareDenominator <= 0 || result <= atLeast(
        floor = BigInt(0),
        value = ceiling
      )) &&
      (base <= 0 || shareNumerator <= 0 || shareDenominator <= 0 || base > ceiling || result >= base) &&
      (base <= 0 || shareNumerator > 0 && shareDenominator > 0 || result == base)
  )

  def decides(manual: Boolean, authority: Boolean, draining: Boolean, decidedToday: BigInt, cap: BigInt): Boolean = {
    !manual && authority && !draining && decidedToday < cap
  }.ensuring(result => !result || !manual && authority && !draining && decidedToday + 1 <= cap)

  def manualNeverAutomatic(authority: Boolean, draining: Boolean, decidedToday: BigInt, cap: BigInt): Boolean = {
    !decides(manual = true, authority = authority, draining = draining, decidedToday = decidedToday, cap = cap)
  }.ensuring(result => result)

  def missingAuthorityRefuses(manual: Boolean, draining: Boolean, decidedToday: BigInt, cap: BigInt): Boolean = {
    !decides(manual = manual, authority = false, draining = draining, decidedToday = decidedToday, cap = cap)
  }.ensuring(result => result)

  def nothingWhileDraining(manual: Boolean, authority: Boolean, decidedToday: BigInt, cap: BigInt): Boolean = {
    !decides(manual = manual, authority = authority, draining = true, decidedToday = decidedToday, cap = cap)
  }.ensuring(result => result)
