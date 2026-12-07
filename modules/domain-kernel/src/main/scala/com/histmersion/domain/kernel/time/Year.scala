package com.histmersion.domain.kernel.time

import com.histmersion.kernel.Newtype

type Year = Year.T

object Year extends Newtype[Long, Historical]:
  extension (year: Year)
    def rawValue: Long = unwrap(year)
    def isBeforeCommonEra: Boolean = unwrap(year) < 0L
    def follows(other: Year): Boolean = unwrap(year) > unwrap(other)
    def elapsedSince(other: Year): Long = unwrap(year) - unwrap(other)
