package com.histmersion
package domain.catalogue.events

import com.histmersion.domain.catalogue.places.PlaceScope

import com.histmersion.api.library.Filter
import com.augustnagro.magnum.Frag
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait EventSourceFilter:
  def eventWhere(filter: Filter, scope: PlaceScope): Frag
