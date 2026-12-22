package com.histmersion
package domain.research.workflows

import domain.research.stored.WorkflowCheckpoints

object ResearchStorage:
  def inferFilter: InferFilter.Codecs = WorkflowCheckpoints.inferFilter
