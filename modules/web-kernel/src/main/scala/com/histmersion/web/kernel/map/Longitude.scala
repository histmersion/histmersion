package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Longitude = Longitude.T

object Longitude extends Newtype[Double, Pure]:
  val west: Longitude = Longitude(-180.0)
  val east: Longitude = Longitude(180.0)

  def degrees(value: Double): Longitude = carry(value)

  def read(text: String): Option[Longitude] =
    text.trim.toDoubleOption.filter(value => value >= -180.0 && value <= 180.0).map(carry)

  extension (longitude: Longitude)
    def inDegrees: Double = unwrap(longitude)

    def wrapped: Longitude =
      val value = unwrap(longitude)
      if value >= -180.0 && value < 180.0 then longitude
      else
        val shifted = (value + 180.0) % 360.0
        carry((if shifted < 0 then shifted + 360.0 else shifted) - 180.0)
