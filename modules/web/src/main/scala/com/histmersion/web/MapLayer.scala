package com.histmersion
package web

import com.raquo.laminar.api.L.*

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum MapLayer(val wire: MapLayer.Wire, val label: MapLayer.Label, val icon: Icon) derives CanEqual:
  case Boundaries extends MapLayer(MapLayer.Wire("boundaries"), MapLayer.Label("Boundaries"), Icon.Region)
  case Sites extends MapLayer(MapLayer.Wire("sites"), MapLayer.Label("Sites"), Icon.PointSite)
  case Media extends MapLayer(MapLayer.Wire("media"), MapLayer.Label("Media"), Icon.PointMedia)
  case Events extends MapLayer(MapLayer.Wire("events"), MapLayer.Label("Events"), Icon.PointEvent)

  case Notes extends MapLayer(MapLayer.Wire("notes"), MapLayer.Label("My notes"), Icon.Note)

object MapLayer:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromWire(s: Wire): Option[MapLayer] = values.find(_.wire.value == s.value.trim.toLowerCase(java.util.Locale.ROOT))
