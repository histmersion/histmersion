package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** A tool the step offers the model: its name, what it does, and its input's JSON Schema as text. */
final case class AiTool(name: AiTool.Name, description: AiTool.Description, input: AiTool.InputSchema) derives CanEqual

object AiTool:
  type Name = Name.T
  object Name extends Plugin.Value[String]

  type Description = Description.T
  object Description extends Plugin.Value[String]

  type InputSchema = InputSchema.T
  object InputSchema extends Plugin.Value[String]

  /** One call the model asked for: the upstream's id for it, the tool's name and its input as JSON text. */
  final case class Call(id: Call.Id, tool: Name, input: Call.Input) derives CanEqual

  object Call:
    type Id = Id.T
    object Id extends Plugin.Value[String]

    type Input = Input.T
    object Input extends Plugin.Value[String]
