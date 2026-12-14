package com.histmersion
package plugin.api

import scala.language.experimental.safe

enum MediaMatchRule derives CanEqual:
  case Museum
  case Map(maxYear: Year)
  case PlaceIds(deeper: Set[MediaMatchRule.PlaceIds.Deeper] = Set.empty)
  case Own

object MediaMatchRule:
  object PlaceIds:
    type Deeper = Deeper.T
    object Deeper extends Plugin.Value[String]
