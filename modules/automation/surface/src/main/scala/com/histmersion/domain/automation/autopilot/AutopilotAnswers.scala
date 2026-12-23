package com.histmersion
package domain.automation.autopilot

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object AutopilotAnswers:
  def controllers(problem: AutopilotControllers.Refused): WireProblem = problem match
    case AutopilotControllers.Refused.UnknownMode(asked) =>
      WireProblem(
        WireProblem.Group("autopilot"),
        Text.problemCase("UnknownMode"),
        Text.text(s"unknown autopilot mode '${asked.shown}' (one of: working, finish, pause)")
      )

  private object Text extends Newtype[String, Pure]:
    private[AutopilotAnswers] def problemCase(raw: String): WireProblem.Case = WireProblem.Case.lift.carried(carry(raw))
    private[AutopilotAnswers] def text(raw: String): WireProblem.Text = WireProblem.Text.lift.carried(carry(raw))
