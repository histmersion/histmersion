package com.histmersion
package domain.kernel.time

import kernel.{Newtype, Refusal}
import kernel.verified.time.AstronomicalYear

import io.github.iltotore.iron.constraint.any.Pure

type Year = Year.T

object Year extends Newtype[Long, Historical]:
  def fromLong(value: Long): Either[Refusal[Year], Year] = refine(value)

  type CalibratedBP = CalibratedBP.T
  object CalibratedBP extends Newtype[Long, Pure]:
    def historical(value: CalibratedBP): Either[Refusal[Year], Year] =
      Year.fromLong(AstronomicalYear.calibratedBeforePresent(unwrap(value)))

  extension (year: Year)
    def signed: BigInt = BigInt(unwrap(year))
    def rawValue: Long = unwrap(year)
    def isBeforeCommonEra: Boolean = unwrap(year) < 0L
    def follows(other: Year): Boolean = unwrap(year) > unwrap(other)
    def elapsedSince(other: Year): Long = unwrap(year) - unwrap(other)
