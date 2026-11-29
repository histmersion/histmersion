package com.histmersion
package web

import com.histmersion.api.ConfidenceStyle
import com.histmersion.api.library.Confidence
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum Certainty:
  case Stated(level: Confidence)
  case Unstated

object Certainty:
  type MarkerClass = MarkerClass.T
  object MarkerClass extends Newtype[String, Pure]
  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

  val NoSay: Certainty = Stated(Confidence.High)

  def of(c: Option[Confidence]): Certainty = c.fold(Unstated)(Stated(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def rank(c: Certainty): Rank = c match
    case Stated(level) => Rank(2 * ConfidenceStyle.rank(level).value)
    case Unstated      => Rank(2 * ConfidenceStyle.rank(Confidence.High).value - 1)

  def worst(items: Iterable[Certainty]): Certainty =
    items.foldLeft(NoSay)((w, c) => if rank(c) < rank(w) then c else w)

  def ofAll(items: Iterable[Option[Confidence]]): Certainty = worst(items.map(of))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def desaturate(rgb: ConfidenceStyle.Rgb, c: Certainty): ConfidenceStyle.Rgb = c match
    case Stated(level) => ConfidenceStyle.desaturate(rgb, level)
    case Unstated      =>
      "\\d+".r.findAllIn(rgb.value).take(3).map(_.toInt).toList match
        case r :: g :: b :: Nil =>
          val grey = (0.299 * r + 0.587 * g + 0.114 * b).round.toInt
          ConfidenceStyle.Rgb(s"rgb($grey,$grey,$grey)")
        case _ => rgb

  def markerClass(c: Certainty): MarkerClass = c match
    case Unstated  => MarkerClass("hd-unstated")
    case Stated(_) => MarkerClass("")

  val UnstatedLabel = "not stated"
