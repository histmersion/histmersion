package com.histmersion
package domain.kernel.time

import kernel.Newtype

type Year = Year.T

object Year extends Newtype[Long, Historical]:
  extension (year: Year)
    def signed: BigInt = BigInt(unwrap(year))
    def rawValue: Long = unwrap(year)
    def isBeforeCommonEra: Boolean = unwrap(year) < 0L
    def follows(other: Year): Boolean = unwrap(year) > unwrap(other)
    def elapsedSince(other: Year): Long = unwrap(year) - unwrap(other)
