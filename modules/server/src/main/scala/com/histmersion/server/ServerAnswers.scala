package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.problem.Problem
import operations.registry.Answers

final class ServerAnswers extends Answers:
  private val parts: ResearchAnswers = ResearchAnswers()

  def wire(problem: Problem): WireProblem = problem match
    case Composition.Unconfigured.Scheduler =>
      UtilAnswers.entry(
        WireProblem.Group("scheduler"),
        WireProblem.Case("Unconfigured"),
        WireProblem.Text("the scheduler is not configured: the managers' tick needs it")
      )
    case _ => parts.wire(problem)
