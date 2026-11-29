package com.histmersion
package domain.library.acquisition

import com.histmersion.domain.automation.worklists.QueueService
import com.histmersion.domain.library.sources.SourceService

trait AcquisitionStores:
  def assessments: AssessmentService
  def candidates: CandidateService
  def quotas: UpstreamQuotaService
  def attempts: AcquireCheckService
  def sources: SourceService
  def queues: QueueService

  def goal(slug: String): Unit
