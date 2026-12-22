package com.histmersion
package domain.research.workflows

import domain.research.stored.{ReviewCheckpoints, WorkflowCheckpoints}

object ResearchStorage:
  def inferFilter: InferFilter.Codecs = WorkflowCheckpoints.inferFilter
  def reviewArticle: ReviewArticle.Codecs = ReviewCheckpoints.codecs
