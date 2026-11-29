package com.histmersion
package web.map

import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Html
import com.histmersion.api.Html.html
import com.histmersion.lint.{tolerated, LintRule}

object Spiderfy:
  type OffsetCoordinate = OffsetCoordinate.T
  object OffsetCoordinate extends Newtype[Double, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure], CountOf
  type Separation = Separation.T
  object Separation extends Newtype[Double, Pure]
  type Side = Side.T
  object Side extends Newtype[Int, Pure]

  val Member = "hd-spider"
  val Fanned = "hd-spidered"
  val Legs = "hd-spider-legs"

  val Z = 2000

  val RingMax = 8

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def offsets(n: Count, separation: Separation): Vector[(OffsetCoordinate, OffsetCoordinate)] =
    offsetsOf(n.value, separation.value).map((x, y) => (OffsetCoordinate(x), OffsetCoordinate(y)))

  private def offsetsOf(n: Int, separation: Double): Vector[(Double, Double)] =
    if n <= 0 then Vector.empty
    else if n == 1 then Vector((0.0, -separation))
    else if n <= RingMax then
      val radius = math.max(separation, separation * n / (2 * math.Pi) * 1.15)
      val step = 2 * math.Pi / n
      val start = -math.Pi / 2 + math.Pi / 6
      Vector.tabulate(n)(i => (radius * math.cos(start + i * step), radius * math.sin(start + i * step)))
    else
      val b = separation / (2 * math.Pi)
      var angle = 2 * math.Pi
      Vector.tabulate(n) { _ =>
        val r = b * angle
        val at = (r * math.cos(angle - math.Pi / 2), r * math.sin(angle - math.Pi / 2))
        angle += separation / r
        at
      }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def legsSvg(offsets: Seq[(OffsetCoordinate, OffsetCoordinate)], side: Side): Html =
    val px = side.value
    val c = px / 2.0
    val lines =
      Html.concat(offsets.map((x, y) => html"""<line x1="$c" y1="$c" x2="${c + x.value}" y2="${c + y.value}"/>"""))
    html"""<svg width="$px" height="$px" viewBox="0 0 $px $px" aria-hidden="true">$lines</svg>"""
