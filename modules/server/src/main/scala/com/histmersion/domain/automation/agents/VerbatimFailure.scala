package com.histmersion
package domain.automation.agents
import com.histmersion.util.problem.{External, Problem}
import com.histmersion.util.problem.Text.sentence

import io.github.iltotore.iron.constraint.any.Pure

final class VerbatimFailure(val description: Problem) extends java.io.IOException(description.sentence)

object VerbatimFailure:

  def describe(model: Problem.Upstream.Name, e: Throwable): Problem = e match
    case v: VerbatimFailure => Problem.Upstream.CallFailed(model, v.description)
    case _                  =>
      Problem.Upstream.CallThrew(
        model,
        External.Reported.of(s"${e.getClass.getSimpleName}: ${Option(e.getMessage).getOrElse("")}")
      )
