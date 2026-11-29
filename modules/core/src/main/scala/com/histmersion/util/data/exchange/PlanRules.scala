package com.histmersion
package util.data.exchange

import com.histmersion.domain.MergePlanner

trait PlanRules:
  def start(in: MergePlanner.Input): PlanRun
