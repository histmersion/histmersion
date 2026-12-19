package com.histmersion
package domain.automation.models

import domain.automation.agents.ToolName
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Message derives CanEqual:
  case User(text: Message.Text)
  case Assistant(text: Message.Text, calls: Vector[Message.Call])
  case ToolResult(call: Message.Call.Id, tool: ToolName, output: Message.Text)

object Message:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def empty: Text = Text("")
    def iteration(iteration: ToolLoop.Iteration, of: ToolLoop.Iteration): Text =
      carry(s"[Iteration ${iteration.count.toString} of ${of.count.toString}]")
    def missingTool(tool: ToolName): Text = carry(s"Tool not found: ${tool.text}")
    extension (text: Text)
      private[models] def blank: Boolean = unwrap(text).isEmpty
      private[models] def excerpt(chars: Int): Text = carry(unwrap(text).trim.take(chars))
    private[models] def written(text: Text): String = unwrap(text)

  final case class Call(id: Call.Id, tool: ToolName, input: Call.Input) derives CanEqual

  object Call:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

    type Input = Input.T
    object Input extends Newtype[String, Pure]
