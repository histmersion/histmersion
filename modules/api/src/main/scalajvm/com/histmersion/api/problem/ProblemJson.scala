package com.histmersion
package api
package problem

import util.problem.Problem
import com.histmersion.lint.{tolerated, LintRule}

private[api] object ProblemJson:

  def bare(text: String): Problem = StoredShapes.read(text)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def unknown(sentence: Problem.Sentence): Option[Problem] = Some(sentence.kept)
