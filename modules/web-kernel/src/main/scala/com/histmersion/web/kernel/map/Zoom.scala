package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{floor, max, min}

type Zoom = Zoom.T

object Zoom extends Newtype[Double, Pure]:
  val outermost: Zoom = Zoom(0.0)
  val innermost: Zoom = Zoom(22.0)

  def level(value: Double): Zoom = carry(value)

  def of(deepest: Tile.Level): Zoom = carry(deepest.depth.toDouble)

  def read(text: String): Option[Zoom] =
    text.trim.toDoubleOption.filter(value => value >= unwrap(outermost) && value <= unwrap(innermost)).map(carry)

  extension (zoom: Zoom)
    def inLevels: Double = unwrap(zoom)

    def within(lowest: Zoom, highest: Zoom): Zoom =
      carry(max(unwrap(lowest), min(unwrap(highest), unwrap(zoom))))

    def tileLevel(deepest: Tile.Level): Tile.Level = Tile.Level.at(floor(unwrap(zoom)).toInt).within(deepest)
