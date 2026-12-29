package com.histmersion
package web.library

import kernel.Newtype
import web.kernel.map.{Camera, Position, Zoom}

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{atan, exp, log, min, tan, Pi}

final case class FindingsView(points: Vector[Position])

object FindingsView:
  private def tile: Double = 256

  private def mercator(latitude: Double): Double = log(tan(Pi / 4 + latitude * Pi / 360))

  private def latitudeOf(mercatorY: Double): Double = (2 * atan(exp(mercatorY)) - Pi / 2) * 180 / Pi

  private def log2(value: Double): Double = log(value) / log(2)

  def camera(shown: FindingsView, screen: FindingsView.Screen): Option[Camera] =
    Option.when(shown.points.nonEmpty) {
      val latitudes = shown.points.map(_.latitude.inDegrees)
      val longitudes = shown.points.map(_.longitude.inDegrees)
      val north = mercator(latitudes.max)
      val south = mercator(latitudes.min)
      val east = longitudes.max
      val west = longitudes.min
      val across = (east - west) / 360
      val tall = (north - south) / (2 * Pi)
      val width = (screen.width - 2 * screen.padding).max(tile)
      val height = (screen.height - 2 * screen.padding).max(tile)
      val fitted = Vector(
        Option.when(across > 0)(log2(width / tile / across)),
        Option.when(tall > 0)(log2(height / tile / tall))
      ).flatten.minOption.fold(screen.deepest)(level => min(level, screen.deepest))
      Camera(
        Position.degrees(latitude = latitudeOf((north + south) / 2), longitude = (east + west) / 2),
        Zoom.level(fitted.max(0))
      )
    }

  final case class Screen(width: Double, height: Double, padding: Double, deepest: Double)

  type Measure = Measure.T
  object Measure extends Newtype[Double, Pure]:
    def value(measure: Measure): Double = unwrap(measure)
