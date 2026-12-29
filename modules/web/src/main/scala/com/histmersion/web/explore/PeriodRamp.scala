package com.histmersion
package web.explore

import api.kernel.style.Token
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{max, min, round}

final case class PeriodRamp(stops: Vector[PeriodRamp.Stop]):
  def at(position: Double): Option[PeriodRamp.Colour] = stopAt(position).map(PeriodRamp.Colour.of)

  def stopAt(position: Double): Option[PeriodRamp.Stop] =
    stops.headOption.map { first =>
      val scaled = max(0.0, min(1.0, position)) * (stops.size - 1)
      val below = scaled.toInt
      val above = min(below + 1, stops.size - 1)
      val share = scaled - below
      val from = stops.lift(below).getOrElse(first)
      val to = stops.lift(above).getOrElse(first)
      def mixed(channel: PeriodRamp.Stop => Int): Int =
        round(channel(from) + (channel(to) - channel(from)) * share).toInt
      PeriodRamp.Stop(red = mixed(_.red), green = mixed(_.green), blue = mixed(_.blue))
    }

  def between(position: Double, first: Double, last: Double): Option[PeriodRamp.Colour] =
    at(if last == first then 0.5 else (position - first) / (last - first))

object PeriodRamp:
  final case class Stop(red: Int, green: Int, blue: Int) derives CanEqual

  object Stop:
    def read(written: String): Option[Stop] =
      val text = written.trim
      val hex = text.stripPrefix("#")
      if text.startsWith("#") && hex.length == 6 && hex.forall(Character.digit(_, 16) >= 0) then
        Some(
          Stop(
            red = Integer.parseInt(hex.take(2), 16),
            green = Integer.parseInt(hex.slice(2, 4), 16),
            blue = Integer.parseInt(hex.drop(4), 16)
          )
        )
      else if text.startsWith("rgb") then
        "\\d+".r.findAllIn(text).take(3).flatMap(_.toIntOption).toVector match
          case Vector(red, green, blue) => Some(Stop(red = red, green = green, blue = blue))
          case _                        => None
      else None

  type Colour = Colour.T

  object Colour extends Newtype[String, Pure]:
    def rgb(red: Int, green: Int, blue: Int): Colour = carry(s"rgb($red,$green,$blue)")
    def of(stop: Stop): Colour = rgb(red = stop.red, green = stop.green, blue = stop.blue)
    def written(text: String): Colour = carry(text)
    extension (colour: Colour) def css: String = unwrap(colour)

  def tokens: Vector[Token] = Vector(Token.Ramp0, Token.Ramp1, Token.Ramp2, Token.Ramp3, Token.Ramp4)

  def read(written: Vector[String]): PeriodRamp = PeriodRamp(written.flatMap(Stop.read))
