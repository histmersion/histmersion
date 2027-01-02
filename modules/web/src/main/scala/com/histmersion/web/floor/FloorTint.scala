package com.histmersion
package web.floor

import scala.math.{pow, round}

final case class FloorTint(red: Double, green: Double, blue: Double) derives CanEqual:
  def toward(other: FloorTint, share: Double): FloorTint =
    val kept = 1 - share
    FloorTint(
      red = red * kept + other.red * share,
      green = green * kept + other.green * share,
      blue = blue * kept + other.blue * share
    )

  def css: String = s"rgb(${FloorTint.channel(red)}, ${FloorTint.channel(green)}, ${FloorTint.channel(blue)})"

  def hex: String = "#" + Vector(red, green, blue).map(value => f"${FloorTint.channel(value)}%02x").mkString

  def luminance: Double =
    def linear(value: Double): Double =
      val unit = value / 255
      if unit <= 0.03928 then unit / 12.92 else pow((unit + 0.055) / 1.055, 2.4)
    0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)

  def contrast(other: FloorTint): Double =
    val (light, dark) =
      if luminance >= other.luminance then (luminance, other.luminance) else (other.luminance, luminance)
    (light + 0.05) / (dark + 0.05)

object FloorTint:
  private def channel(value: Double): Int = round(value.max(0).min(255)).toInt

  def parse(text: String): Option[FloorTint] =
    val trimmed = text.trim
    val hex = trimmed.stripPrefix("#")
    if trimmed.startsWith("#") && hex.length == 6 && hex.forall(Character.digit(_, 16) >= 0) then
      for
        red <- hexPair(hex, 0)
        green <- hexPair(hex, 2)
        blue <- hexPair(hex, 4)
      yield FloorTint(red = red, green = green, blue = blue)
    else if trimmed.startsWith("#") && hex.length == 3 && hex.forall(Character.digit(_, 16) >= 0) then
      for
        red <- hexPair(s"${hex(0)}${hex(0)}", 0)
        green <- hexPair(s"${hex(1)}${hex(1)}", 0)
        blue <- hexPair(s"${hex(2)}${hex(2)}", 0)
      yield FloorTint(red = red, green = green, blue = blue)
    else if trimmed.startsWith("rgb") then
      trimmed.dropWhile(_ != '(').drop(1).takeWhile(_ != ')').split("[,\\s/]+").toVector.filter(_.nonEmpty) match
        case Vector(red, green, blue, _*) =>
          for
            r <- red.toDoubleOption
            g <- green.toDoubleOption
            b <- blue.toDoubleOption
          yield FloorTint(red = r, green = g, blue = b)
        case _ => None
    else None

  private def hexPair(text: String, at: Int): Option[Double] =
    val digits = text.slice(at, at + 2)
    Option.when(digits.length == 2 && digits.forall(Character.digit(_, 16) >= 0))(
      (Character.digit(digits(0), 16) * 16 + Character.digit(digits(1), 16)).toDouble
    )
