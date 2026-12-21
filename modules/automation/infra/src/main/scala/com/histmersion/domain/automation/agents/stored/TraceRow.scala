package com.histmersion
package domain.automation.agents.stored

import domain.automation.agents.{Checkpoint, StepAttempt, StepState, ToolName}

import com.augustnagro.magnum.{sql, Frag}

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
):
  def decoded: StepAttempt.Message =
    StepAttempt.Message(n, role, content = content, tool = tool, input = input, result = result, latency = latency)

private[agents] object TraceRow:
  type Tuple = (
      (Checkpoint.Seq, StepState.Attempt, StepAttempt.Message.Number),
      (StepAttempt.Message.Role, Option[StepAttempt.Message.Text], Option[ToolName]),
      (Option[StepAttempt.Message.Text], Option[StepAttempt.Message.Text], Option[StepAttempt.Message.Latency])
  )

  def fromTuple(tuple: Tuple): TraceRow =
    TraceRow(
      seq = tuple._1._1,
      attempt = tuple._1._2,
      n = tuple._1._3,
      role = tuple._2._1,
      content = tuple._2._2,
      tool = tuple._2._3,
      input = tuple._3._1,
      result = tuple._3._2,
      latency = tuple._3._3
    )

  def columns: Frag = sql"seq, attempt, n, role, content, tool_name, tool_input, tool_result, latency_ms"
