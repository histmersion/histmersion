package com.histmersion
package api.research.workflows

import com.histmersion.api.WireEnumValues
import com.histmersion.api.json.WireCases

enum LessonSource(val wire: WireEnumValues.Wire) derives CanEqual:
  case Rejection extends LessonSource(WireEnumValues.Wire("rejection"))
  case Recheck extends LessonSource(WireEnumValues.Wire("recheck"))

object LessonSource extends WireCases[LessonSource]:
  def spelled(e: LessonSource): WireEnumValues.Wire = e.wire
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire = w.lowered
