package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentTool
import domain.automation.agents.ToolName
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class ModelTurn(
    text: Option[Message.Text],
    calls: Vector[Message.Call],
    stop: ModelTurn.Stop,
    usage: Option[Usage],
    servedBy: ModelTurn.ServedBy
) derives CanEqual

object ModelTurn:
  enum Stop derives CanEqual:
    case EndTurn, ToolUse, MaxTokens, Other

  type ServedBy = ServedBy.T
  object ServedBy extends Newtype[String, Pure]

  final case class Offered(
      name: ToolName,
      description: AgentTool.Contribution.Description,
      input: AgentTool.Contribution.Schema
  ) derives CanEqual

  final case class Request(
      system: ToolLoop.System,
      messages: Vector[Message],
      tools: Vector[Offered],
      answer: Answer.Shape,
      maxTokens: ToolLoop.MaxTokens,
      iteration: ToolLoop.Iteration,
      maxIterations: ToolLoop.Iteration
  ) derives CanEqual
