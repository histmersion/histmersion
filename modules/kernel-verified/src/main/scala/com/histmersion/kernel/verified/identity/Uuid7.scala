package com.histmersion.kernel.verified.identity

import stainless.lang.StaticChecks.*

object Uuid7:
  final val TimestampMask = 0xffffffffffffL
  final val RandomAMask = 0xfffL
  final val RandomBMask = 0x3fffffffffffffffL

  def high(epochMillis: Long, randomA: Long): Long = {
    ((epochMillis & TimestampMask) << 16) | 0x7000L | (randomA & RandomAMask)
  }.ensuring(result =>
    ((result >>> 12) & 0xfL) == 7L && (result >>> 16) == (epochMillis & TimestampMask) &&
      (result & RandomAMask) == (randomA & RandomAMask)
  )

  def low(randomB: Long): Long = {
    (randomB & RandomBMask) | 0x8000000000000000L
  }.ensuring(result => (result >>> 62) == 2L && (result & RandomBMask) == (randomB & RandomBMask))

  def epochMillis(high: Long): Long = {
    high >>> 16
  }.ensuring(result => result >= 0L && result <= TimestampMask)
