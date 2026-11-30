package com.histmersion
package web.map

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum MapMotion(val wire: MapMotion.Wire, val label: MapMotion.Label) derives CanEqual:
  case System extends MapMotion(MapMotion.Wire("system"), MapMotion.Label("Follow the system"))
  case Always extends MapMotion(MapMotion.Wire("always"), MapMotion.Label("Always animate"))
  case Never extends MapMotion(MapMotion.Wire("never"), MapMotion.Label("Never animate"))

object MapMotion:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromWire(s: Wire): Option[MapMotion] =
    values.find(_.wire.value == s.value.trim.toLowerCase(java.util.Locale.ROOT))

  def animates(m: MapMotion, systemReduced: MotionPref.SystemReduced): Boolean = m match
    case System => !systemReduced.reduced
    case Always => true
    case Never  => false

  def heldBySystem(m: MapMotion, systemReduced: MotionPref.SystemReduced): Boolean =
    m == System && systemReduced.reduced

  def mapLibreReduce(m: MapMotion): Option[Boolean] = m match
    case System => None
    case Always => Some(false)
    case Never  => Some(true)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def attribute(animates: Boolean): String = if animates then "animate" else "still"
