package com.histmersion
package web.explore.results

import api.library.search.Histogram

enum Grouping derives CanEqual:
  case Time
  case Region
  case TimeRegion

  def axis: Histogram.Axis = this match
    case Time       => Histogram.Axis("time")
    case Region     => Histogram.Axis("region")
    case TimeRegion => Histogram.Axis("time,region")

  def label: String = this match
    case Time       => "By time"
    case Region     => "By region"
    case TimeRegion => "Time × region"
