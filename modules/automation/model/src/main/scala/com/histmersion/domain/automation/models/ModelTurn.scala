package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentTool
import domain.automation.agents.ToolName
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets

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
  ) derives CanEqual:
    def sent: Written.Bytes = Written.Bytes.of(this)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[models] def count(bytes: Bytes): Long = unwrap(bytes)
      private[models] def of(request: Request): Bytes =
        val messages = request.messages.iterator.map {
          case Message.User(text)                   => utf8(text)
          case Message.Assistant(text, calls)       => utf8(text) + calls.iterator.map(call).sum
          case Message.ToolResult(id, tool, output) => utf8(id) + utf8(tool) + utf8(output)
        }.sum
        val tools = request.tools.iterator.map(tool => utf8(tool.name) + utf8(tool.description) + utf8(tool.input)).sum
        val answer = utf8(request.answer.schema) + request.answer.description.fold(0L)(description => utf8(description))
        carry(utf8(request.system) + messages + tools + answer)

      private def call(asked: Message.Call): Long = utf8(asked.id) + utf8(asked.tool) + utf8(asked.input)

    private[models] def utf8[F, D](value: F)(using source: Newtype.Lift[F, String, D]): Long =
      unwrap(lift.carried(value)).getBytes(StandardCharsets.UTF_8).length.toLong
