package com.histmersion
package domain.automation.goals

import domain.automation.stored.GoalCheckpoints

object GoalPlanStorage:
  def apply(): GoalPlanning.Codecs = GoalCheckpoints.codecs
