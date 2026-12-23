package com.histmersion
package domain.automation.autopilot

final case class GoalPlanCheck(
    subGoals: AutopilotPolicy.Count,
    queries: AutopilotPolicy.Count,
    works: AutopilotPolicy.Count,
    depth: AutopilotPolicy.Count,
    openSubGoals: AutopilotPolicy.Count
) derives CanEqual:
  def verdict(
      deepest: AutopilotPolicy.Count,
      today: AutopilotPolicy.Count,
      cap: AutopilotPolicy.Count,
      mostOpen: AutopilotPolicy.Count
  ): Ruling =
    val proposed = AutopilotPolicy.Count.counted(subGoals) + AutopilotPolicy.Count.counted(queries) +
      AutopilotPolicy.Count.counted(works)
    if proposed == 0 then Ruling.Reject(Ruling.Rejected.ProposesNothing)
    else if AutopilotPolicy.Count.counted(subGoals) > 0 &&
      AutopilotPolicy.Count.number(depth) >= AutopilotPolicy.Count.number(deepest)
    then Ruling.Reject(Ruling.Rejected.TooDeep(subGoals = subGoals, depth = depth, deepest = deepest))
    else if AutopilotPolicy.Count.counted(today) >= AutopilotPolicy.Count.number(cap) then
      Ruling.Leave(Ruling.Held.CapReached(today = today, cap = cap))
    else if AutopilotPolicy.Count.counted(subGoals) > 0 &&
      AutopilotPolicy.Count.counted(openSubGoals) + AutopilotPolicy.Count.counted(subGoals) >
        AutopilotPolicy.Count.counted(mostOpen)
    then Ruling.Leave(Ruling.Held.OpenSubGoals(open = openSubGoals, proposed = subGoals, most = mostOpen))
    else
      Ruling.Approve(
        Ruling.Approved.GoalPlan(
          subGoals = subGoals,
          queries = queries,
          works = works,
          depth = depth,
          deepest = deepest,
          today = today,
          cap = cap
        )
      )
