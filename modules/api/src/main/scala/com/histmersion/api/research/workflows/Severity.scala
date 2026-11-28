package com.histmersion
package api.research.workflows

import com.histmersion.api.WireEnumValues
import com.histmersion.api.json.WireCases
import io.github.iltotore.iron.constraint.any.Pure

enum Severity(val wire: Severity.Wire) derives CanEqual:
  case Major extends Severity(Severity.Wire("major"))
  case Minor extends Severity(Severity.Wire("minor"))

object Severity extends WireCases[Severity]:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def spelled(e: Severity): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire = w.lowered
