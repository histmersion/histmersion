package com.histmersion
package domain.library.workflows

import domain.library.stored.{AcquisitionCheckpoints, EnrichmentCheckpoints, WorkflowCheckpoints}

object WorkflowStorage:
  def currency: CurrencyCheck.Codecs = WorkflowCheckpoints.currency
  def enrichment: EnrichSource.Codecs = EnrichmentCheckpoints.codecs
  def acquisition: AcquisitionSweep.Codecs = AcquisitionCheckpoints.codecs
