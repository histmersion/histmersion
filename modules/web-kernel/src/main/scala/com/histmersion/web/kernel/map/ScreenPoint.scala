package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{cos, hypot, sin, Pi}

final case class ScreenPoint(x: ScreenPoint.Coordinate, y: ScreenPoint.Coordinate) derives CanEqual:
  def shifted(offset: ScreenPoint): ScreenPoint =
    ScreenPoint.at(x = x.number + offset.x.number, y = y.number + offset.y.number)
  def distance(other: ScreenPoint): Double = hypot(x.number - other.x.number, y.number - other.y.number)

object ScreenPoint:
  type Coordinate = Coordinate.T
  object Coordinate extends Newtype[Double, Pure]:
    private[map] def of(number: Double): Coordinate = carry(number)
    extension (coordinate: Coordinate) def number: Double = unwrap(coordinate)

  def at(x: Double, y: Double): ScreenPoint = ScreenPoint(x = Coordinate.of(x), y = Coordinate.of(y))

  def ring(total: Int, separation: Viewport.Pixels): Vector[ScreenPoint] =
    if total <= 0 then Vector.empty
    else
      val radius = separation.inPixels.max(separation.inPixels / (2 * sin(Pi / total.max(2))))
      Vector.tabulate(total) { index =>
        val angle = 2 * Pi * index / total - Pi / 2
        at(x = radius * cos(angle), y = radius * sin(angle))
      }
