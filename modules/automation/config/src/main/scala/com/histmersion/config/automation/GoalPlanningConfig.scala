package com.histmersion
package config.automation

import domain.automation.goals.{GoalPlanning, PlanGoal}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class GoalPlanningConfig(
    maxSubGoals: PlanGoal.Limit,
    maxQueries: PlanGoal.Limit,
    maxWorks: PlanGoal.Limit,
    queryChars: PlanGoal.Limit
) derives ConfigReader:
  def caps: PlanGoal.Caps = PlanGoal.Caps(
    subGoals = maxSubGoals,
    queries = maxQueries,
    works = maxWorks,
    queryChars = queryChars
  )

object GoalPlanningConfig:
  def settings(root: Config): Either[ConfigDecodingError, GoalPlanning.Settings] =
    for
      plan <- caps(root)
      steps <- StepConfig.limits(root)
      limit <- RunWatchdogConfig.providerLimit(root)
    yield GoalPlanning.Settings(plan, steps, limit)

  def caps(root: Config): Either[ConfigDecodingError, PlanGoal.Caps] =
    ConfigReader[GoalPlanningConfig].from(root.getValue("histmersion.agents.plan")).map(_.caps)
