package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** One entry of the conversation so far, oldest first. */
enum AiMessage derives CanEqual:
  /** The step's prompt, with the untrusted data in it, or a note of the host's loop. */
  case User(text: AiMessage.Text)

  /** What the model answered on an earlier call: its text and the tools it called. */
  case Assistant(text: AiMessage.Text, toolCalls: Vector[AiTool.Call])

  /** What the host's run of one tool call answered, the call's output as text. */
  case ToolResult(call: AiTool.Call.Id, tool: AiTool.Name, output: AiMessage.Text)

object AiMessage:
  type Text = Text.T
  object Text extends Plugin.Value[String]
