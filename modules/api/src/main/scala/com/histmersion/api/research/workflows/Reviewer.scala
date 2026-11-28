package com.histmersion
package api.research.workflows

import com.histmersion.api.WireEnumValues
import com.histmersion.api.json.WireCases
import io.github.iltotore.iron.constraint.any.Pure

enum Reviewer(val wire: Reviewer.Wire) derives CanEqual:
  case Mechanical extends Reviewer(Reviewer.Wire("mechanical"))
  case Rules extends Reviewer(Reviewer.Wire("rules"))
  case ColdReader extends Reviewer(Reviewer.Wire("cold-reader"))
  case Skeptic extends Reviewer(Reviewer.Wire("skeptic"))

object Reviewer extends WireCases[Reviewer]:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def spelled(e: Reviewer): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire = w.lowered
