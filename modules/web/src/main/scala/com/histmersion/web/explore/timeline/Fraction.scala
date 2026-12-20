package com.histmersion
package web.explore.timeline

import kernel.Newtype
import web.windows.Px

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{max, min}

type Fraction = Fraction.T

object Fraction extends Newtype[Double, Pure]:
  def none: Fraction = carry(0.0)
  def whole: Fraction = carry(1.0)

  def of(part: Px, whole: Px): Fraction = ratio(part = pixels(part), whole = pixels(whole))

  private def pixels(px: Px): Double = unwrap(lift.carried[Px, Pure](px))

  private[timeline] def ratio(part: Double, whole: Double): Fraction = carry(if whole <= 0.0 then 0.0 else part / whole)

  extension (fraction: Fraction)
    private[timeline] def share: Double = unwrap(fraction)
    def across(whole: Px): Px = Px.of(unwrap(fraction) * pixels(whole))
    def clipped: Fraction = carry(min(1.0, max(0.0, unwrap(fraction))))
    def -(other: Fraction): Fraction = carry(unwrap(fraction) - unwrap(other))
    def <=(other: Fraction): Boolean = unwrap(fraction) <= unwrap(other)
