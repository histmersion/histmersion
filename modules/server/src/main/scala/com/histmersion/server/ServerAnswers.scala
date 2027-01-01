package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.problem.Problem
import operations.registry.Answers

final class ServerAnswers extends Answers:
  private val parts: ResearchAnswers = ResearchAnswers()

  def wire(problem: Problem): WireProblem = parts.wire(problem)
