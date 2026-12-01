package com.histmersion
package domain.automation.agents

import com.histmersion.domain.automation.agents.AgentRepo

import java.time.Instant
import com.histmersion.util.jobs.Job
import io.github.iltotore.iron.constraint.any.Pure

final private[automation] case class MessageRecordState(
    jobId: Job.Id,
    seq: MessageRecordState.Seq,
    attempt: MessageRecordState.Attempt,
    message: AgentRepo.MessageRecord,
    createdAt: Instant
)

private[automation] object MessageRecordState:
  type Seq = Seq.T
  object Seq extends Newtype[Int, Pure]
  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]
