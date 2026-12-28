package com.histmersion
package web.explore.timeline

import scala.annotation.tailrec
import scala.math.{abs, min, round}

final case class Curve(points: Vector[Curve.Point]):
  def line: String =
    points.headOption.fold("")(first => s"M ${Curve.number(first.x)} ${Curve.number(first.y)}$segments")

  def area: String = points.headOption.fold("") { first =>
    val start =
      s"M ${Curve.number(first.x)} ${Curve.number(Curve.height)} L ${Curve.number(first.x)} ${Curve.number(first.y)}"
    points.lastOption.filter(_ => points.size > 1) match
      case Some(last) => s"$start$segments L ${Curve.number(last.x)} ${Curve.number(Curve.height)} Z"
      case None       =>
        val next = Curve.number(first.x + Curve.sliver)
        s"$start L $next ${Curve.number(first.y)} L $next ${Curve.number(Curve.height)} Z"
  }

  def nearest(at: Fraction): Option[Curve.Point] =
    val x = at.share * Curve.width
    points.minByOption(point => abs(point.x - x))

  private def segments: String =
    val slopes = Curve.tangents(points)
    points.indices
      .drop(1)
      .map { index =>
        val from = points(index - 1)
        val to = points(index)
        val third = (to.x - from.x) / 3
        val controls = Vector(
          from.x + third,
          from.y + third * slopes(index - 1),
          to.x - third,
          to.y - third * slopes(index),
          to.x,
          to.y
        )
        controls.map(Curve.number).mkString(" C ", " ", "")
      }
      .mkString

object Curve:
  final case class Point(x: Double, y: Double, bar: Bar) derives CanEqual:
    def middle: Fraction = Fraction.ratio(part = x, whole = width)

  def width: Double = 1000.0

  def height: Double = 100.0

  def top: Double = 4.0

  def sliver: Double = 1.0

  def viewBox: String = s"0 0 ${number(width)} ${number(height)}"

  def of(bars: Vector[Bar]): Curve =
    Curve(
      bars.map(bar =>
        Point(
          x = (bar.left.share + bar.right.share) / 2 * width,
          y = height - bar.height.share * (height - top),
          bar = bar
        )
      )
    )

  def tangents(points: Vector[Point]): Vector[Double] =
    val count = points.size
    def secant(index: Int): Double =
      val run = points(index + 1).x - points(index).x
      if run == 0.0 then 0.0 else (points(index + 1).y - points(index).y) / run
    def sign(slope: Double): Double = if slope > 0 then 1.0 else if slope < 0 then -1.0 else 0.0
    def inner(index: Int): Double =
      val before = points(index).x - points(index - 1).x
      val after = points(index + 1).x - points(index).x
      val left = secant(index - 1)
      val right = secant(index)
      val weighted = if before + after == 0.0 then 0.0 else (left * after + right * before) / (before + after)
      (sign(left) + sign(right)) * min(min(abs(left), abs(right)), 0.5 * abs(weighted))
    def end(from: Int, to: Int, neighbour: Double): Double =
      val run = points(to).x - points(from).x
      if run == 0.0 then neighbour else (3 * (points(to).y - points(from).y) / run - neighbour) / 2
    @tailrec
    def inners(index: Int, built: Vector[Double]): Vector[Double] =
      if index >= count - 1 then built else inners(index + 1, built :+ inner(index))
    count match
      case 0 => Vector.empty
      case 1 => Vector(0.0)
      case 2 =>
        val slope = secant(0)
        Vector(slope, slope)
      case _ =>
        val middle = inners(1, Vector.empty)
        (end(0, 1, middle.head) +: middle) :+ end(count - 2, count - 1, middle.last)

  def number(value: Double): String =
    val rounded = round(value * 100) / 100.0
    if rounded == rounded.toLong.toDouble then rounded.toLong.toString else rounded.toString
