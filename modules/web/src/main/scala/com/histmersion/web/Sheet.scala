package com.histmersion
package web

import com.raquo.laminar.api.L.*
import com.histmersion.api.VocabularyCodecs.given
import org.scalajs.dom
import org.scalajs.dom.window

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum Sheet(val wire: Sheet.Wire) derives CanEqual:
  case Peek extends Sheet(Sheet.Wire("peek"))
  case Half extends Sheet(Sheet.Wire("half"))
  case Full extends Sheet(Sheet.Wire("full"))

object Sheet:
  type Fraction = Fraction.T
  object Fraction extends Newtype[Double, Pure]
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromWire(s: String): Option[Sheet] = values.find(_.wire == Wire(s.trim.toLowerCase(java.util.Locale.ROOT)))

  def next(s: Sheet): Sheet = s match
    case Peek => Half
    case Half => Full
    case Full => Peek

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def nearest(fraction: Fraction, peek: Fraction, full: Fraction): Sheet =
    List[(Sheet, Double)](Peek -> peek.value, Half -> 0.5, Full -> full.value)
      .minBy((_, f) => math.abs(f - fraction.value))
      ._1
