package com.histmersion
package domain.library.workflows

import domain.library.stored.WorkflowCheckpoints

object WorkflowStorage:
  def currency: CurrencyCheck.Codecs = WorkflowCheckpoints.currency
