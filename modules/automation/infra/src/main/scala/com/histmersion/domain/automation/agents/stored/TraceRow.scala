package com.histmersion
package domain.automation.agents.stored

import domain.automation.agents.{Checkpoint, StepAttempt, StepState, ToolName}
import kernel.boundary.db.NewtypeDb.given

import com.augustnagro.magnum.DbCodec

final private[agents] case class TraceRow(
    seq: Checkpoint.Seq,
    attempt: StepState.Attempt,
    n: StepAttempt.Message.Number,
    role: StepAttempt.Message.Role,
    content: Option[StepAttempt.Message.Text],
    tool: Option[ToolName],
    input: Option[StepAttempt.Message.Text],
    result: Option[StepAttempt.Message.Text],
    latency: Option[StepAttempt.Message.Latency]
) derives DbCodec:
  def decoded: StepAttempt.Message =
    StepAttempt.Message(n, role, content = content, tool = tool, input = input, result = result, latency = latency)
