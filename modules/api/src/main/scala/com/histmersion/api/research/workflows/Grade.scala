package com.histmersion
package api.research.workflows

import com.histmersion.api.WireEnumValues
import com.histmersion.api.json.WireCases
import io.github.iltotore.iron.constraint.any.Pure

enum Grade(val wire: Grade.Wire) derives CanEqual:
  case Pass extends Grade(Grade.Wire("PASS"))
  case Minor extends Grade(Grade.Wire("MINOR"))
  case Major extends Grade(Grade.Wire("MAJOR"))

object Grade extends WireCases[Grade]:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def spelled(e: Grade): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire = w.uppered
