package com.histmersion
package domain.automation.agents

import com.histmersion.domain.CompareRuns

trait OutputComparison:

  def enrich(runs: List[CompareRuns.Run]): List[CompareRuns.EnrichSide] = Nil

  def review(runs: List[CompareRuns.Run]): List[CompareRuns.ReviewSide] = Nil

  def overlaps(runs: List[CompareRuns.Run]): List[CompareRuns.MajorOverlap] = Nil

object OutputComparison:

  val none: OutputComparison = new OutputComparison {}
