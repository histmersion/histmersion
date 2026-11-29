package com.histmersion
package domain.automation

import com.histmersion.domain.automation.goals.{GoalMergeRules, GoalsCarried}
import com.histmersion.domain.automation.worklists.{QueueCarried, QueueItemMergeRules}
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}

object AutomationExchange:

  val carried: List[CarriedKind] = List(GoalsCarried.goals, QueueCarried.items, GoalsCarried.aliases)

  val mergeRules: List[MergeRules] = List(GoalMergeRules, QueueItemMergeRules)
