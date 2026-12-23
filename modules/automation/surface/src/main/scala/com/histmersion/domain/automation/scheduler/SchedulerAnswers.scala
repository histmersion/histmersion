package com.histmersion
package domain.automation.scheduler

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object SchedulerAnswers:
  def service(problem: SchedulerService.Refused): WireProblem = problem match
    case SchedulerService.Refused.NoOpenItem(target) =>
      entry(problemCase = "NoOpenItem", text = s"no open manager item has the target '${target.shown}'")

  def controllers(problem: SchedulerControllers.Refused): WireProblem = problem match
    case SchedulerControllers.Refused.UnknownStrategy(asked) =>
      entry(
        problemCase = "UnknownStrategy",
        text = s"unknown strategy '${asked.shown}' (one of: goal-first, type-balanced, default)"
      )
    case SchedulerControllers.Refused.UnknownAction(asked) =>
      entry(problemCase = "UnknownAction", text = s"no focus action '${asked.shown}': pin, unpin, priority or max")
    case SchedulerControllers.Refused.NoGoal =>
      entry(problemCase = "NoGoal", text = "pin, unpin and priority name a goal")

  private def entry(problemCase: String, text: String): WireProblem =
    WireProblem(WireProblem.Group("scheduler"), Text.problemCase(problemCase), Text.text(text))

  private object Text extends Newtype[String, Pure]:
    private[SchedulerAnswers] def problemCase(raw: String): WireProblem.Case = WireProblem.Case.lift.carried(carry(raw))
    private[SchedulerAnswers] def text(raw: String): WireProblem.Text = WireProblem.Text.lift.carried(carry(raw))
