package com.histmersion
package domain.research.workflows

import domain.automation.agents.{RunApprovals, RunSteps}
import domain.research.stored.{CompileCheckpoints, ProposeCheckpoints, ReviewCheckpoints, WorkflowCheckpoints}

object ResearchStorage:
  def inferFilter: InferFilter.Codecs = WorkflowCheckpoints.inferFilter
  def reviewArticle: ReviewArticle.Codecs = ReviewCheckpoints.codecs
  def compileArticle(decided: RunSteps.Codec[RunApprovals.Decided]): CompileArticle.Codecs =
    CompileCheckpoints.codecs(decided)
  def proposeArticles: ProposeArticles.Codecs = ProposeCheckpoints.codecs
