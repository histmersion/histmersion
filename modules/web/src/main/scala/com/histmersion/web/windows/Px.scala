package com.histmersion
package web.windows

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{abs, max, min}

type Px = Px.T

object Px extends Newtype[Double, Pure]:
  def of(pixels: Double): Px = carry(pixels)

  extension (px: Px)
    def +(other: Px): Px = carry(unwrap(px) + unwrap(other))
    def -(other: Px): Px = carry(unwrap(px) - unwrap(other))
    def scaled(factor: Double): Px = carry(unwrap(px) * factor)
    def atLeast(floor: Px): Px = carry(max(unwrap(px), unwrap(floor)))
    def atMost(ceiling: Px): Px = carry(min(unwrap(px), unwrap(ceiling)))
    def clamped(floor: Px, ceiling: Px): Px = px.atMost(ceiling).atLeast(floor)
    def <=(other: Px): Boolean = unwrap(px) <= unwrap(other)
    def magnitude: Px = carry(abs(unwrap(px)))
    def rightward: Boolean = unwrap(px) > 0
