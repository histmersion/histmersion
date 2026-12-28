package com.histmersion
package web.explore.timeline

import api.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.math.{floorMod, max, min, round}

type Astronomical = Astronomical.T

object Astronomical extends Newtype[Long, Pure]:
  def of(year: Year): Astronomical =
    val signed = unwrap(lift.carried[Year, Pure](year))
    carry(if signed < 0 then signed + 1 else signed)

  private def signed(year: Astronomical): Long =
    val counted = unwrap(year)
    if counted <= 0 then counted - 1 else counted

  extension (year: Astronomical)
    def historical: Year = Year.lift.carried[Astronomical, Pure](carry(signed(year)))
    def until(later: Astronomical): Length = Length.between(start = unwrap(year), end = unwrap(later))
    def plus(length: Length): Astronomical = carry(unwrap(year) + length.years)
    def minus(length: Length): Astronomical = carry(unwrap(year) - length.years)
    def earlier(other: Astronomical): Astronomical = carry(min(unwrap(year), unwrap(other)))
    def later(other: Astronomical): Astronomical = carry(max(unwrap(year), unwrap(other)))
    def before(other: Astronomical): Boolean = unwrap(year) < unwrap(other)

  def bucketsHeld(first: Astronomical, last: Astronomical, width: Length): Long =
    val low = signed(first)
    val high = signed(last)
    val step = max(1L, width.years)
    (high - (low - floorMod(low, step))) / step + 1

  def marks(first: Astronomical, end: Astronomical, most: Int): Vector[Astronomical] =
    val low = signed(first)
    val high = signed(end)
    if most <= 0 || high <= low then Vector.empty
    else
      val step = Length.rounder(max(1L, (high - low) / most.toLong))
      val opening = if floorMod(low, step) == 0 then low else low - floorMod(low, step) + step
      Iterator
        .iterate(opening)(_ + step)
        .takeWhile(_ < high)
        .filter(_ != 0)
        .map(mark => carry(if mark < 0 then mark + 1 else mark))
        .toVector

  type Length = Length.T

  object Length extends Newtype[Long, Pure]:
    def one: Length = carry(1L)

    private[Astronomical] def between(start: Long, end: Long): Length = carry(end - start)

    extension (length: Length)
      private[Astronomical] def years: Long = unwrap(length)
      def scaled(factor: Double): Length = carry(round(unwrap(length) * factor))
      def share(whole: Length): Fraction =
        Fraction.ratio(part = unwrap(length).toDouble, whole = unwrap(whole).toDouble)
      def atLeast(floor: Length): Length = carry(max(unwrap(length), unwrap(floor)))
      def atMost(ceiling: Length): Length = carry(min(unwrap(length), unwrap(ceiling)))
      def positive: Boolean = unwrap(length) > 0

    def part(fraction: Fraction, of: Length): Length = carry(round(fraction.share * unwrap(of)))

    def bucket(first: Astronomical, last: Astronomical, slots: Slots, most: Slots): Length =
      val years = max(1L, unwrap(first.until(last)) + 1)
      val least = max(1L, ceilDiv(numerator = years, denominator = slots.count.toLong))
      val ceiling = max(2L, most.count.toLong)
      @tailrec def fitting(width: Long): Long =
        if bucketsHeld(first = first, last = last, width = carry(width)) <= ceiling then width
        else fitting(rounder(width + 1))
      carry(fitting(rounder(least)))

    def isRound(length: Length): Boolean = rounder(unwrap(length)) == unwrap(length)

    private[Astronomical] def rounder(least: Long): Long =
      @tailrec def loop(power: Long): Long =
        if power >= least then power
        else if 2 * power >= least then 2 * power
        else if 5 * power >= least then 5 * power
        else loop(power * 10)
      loop(1L)

    private def ceilDiv(numerator: Long, denominator: Long): Long =
      val divisor = max(1L, denominator)
      (numerator + divisor - 1) / divisor
