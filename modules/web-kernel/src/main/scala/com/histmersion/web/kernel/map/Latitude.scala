package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{max, min}

type Latitude = Latitude.T

object Latitude extends Newtype[Double, Pure]:
  val mercatorLimit: Latitude = Latitude(85.0511287798066)

  def degrees(value: Double): Latitude = carry(value)

  def read(text: String): Option[Latitude] =
    text.trim.toDoubleOption.filter(value => value >= -90.0 && value <= 90.0).map(carry)

  extension (latitude: Latitude)
    def inDegrees: Double = unwrap(latitude)

    def inMercator: Latitude =
      val limit = unwrap(mercatorLimit)
      carry(max(-limit, min(limit, unwrap(latitude))))
