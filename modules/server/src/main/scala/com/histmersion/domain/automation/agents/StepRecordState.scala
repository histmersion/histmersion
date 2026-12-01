package com.histmersion
package domain.automation.agents

import com.histmersion.domain.automation.agents.AgentRepo

import java.time.Instant
import com.histmersion.util.jobs.Job

final private[automation] case class StepRecordState(jobId: Job.Id, step: AgentRepo.StepRecord, finishedAt: Instant)
