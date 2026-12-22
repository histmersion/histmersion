package com.histmersion
package domain.library.workflows

import domain.library.stored.{EnrichmentCheckpoints, WorkflowCheckpoints}

object WorkflowStorage:
  def currency: CurrencyCheck.Codecs = WorkflowCheckpoints.currency
  def enrichment: EnrichSource.Codecs = EnrichmentCheckpoints.codecs
