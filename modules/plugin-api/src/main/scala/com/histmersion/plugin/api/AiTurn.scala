package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** What one call answered: its text when it said any (the final answer is JSON matching the step's answer schema), the
  * tools the model called (the host runs them and calls again), why it stopped, the tokens it spent when the upstream
  * says, and the model that served it when the upstream names one.
  */
final case class AiTurn(
    text: Option[AiTurn.Text],
    toolCalls: Vector[AiTool.Call],
    stop: AiStop,
    usage: Option[AiUsage],
    servedBy: Option[AiTurn.ServedBy]
) derives CanEqual

object AiTurn:
  type Text = Text.T
  object Text extends Plugin.Value[String]

  type ServedBy = ServedBy.T
  object ServedBy extends Plugin.Value[String]

  /** One model call. `model` is the id after the provider's prefix (`claude-sonnet-4-5` of
    * `anthropic:claude-sonnet-4-5`). `system` is the host's prompt and carries no untrusted data. `messages` is the
    * conversation so far, the step's prompt first. `tools` are offered on this call only: none on the last iteration,
    * so the model answers. `answer` is the JSON Schema the final answer must match, as the host renders it, with its
    * `$schema` marker; the host decodes and validates the answer whatever the provider does with it. `maxTokens` bounds
    * the call's output tokens; `iteration` is this call's place in the step's loop, 1-based, of at most
    * `maxIterations`.
    */
  final case class Request(
      model: Request.Model,
      system: Request.System,
      messages: Vector[AiMessage],
      tools: Vector[AiTool],
      answer: Option[Request.Answer],
      maxTokens: Request.MaxTokens,
      iteration: Request.Iteration,
      maxIterations: Request.MaxIterations
  ) derives CanEqual

  object Request:
    type Model = Model.T
    object Model extends Plugin.Value[String]

    type System = System.T
    object System extends Plugin.Value[String]

    type MaxTokens = MaxTokens.T
    object MaxTokens extends Plugin.Value[Int]

    type Iteration = Iteration.T
    object Iteration extends Plugin.Value[Int]

    type MaxIterations = MaxIterations.T
    object MaxIterations extends Plugin.Value[Int]

    /** The answer's JSON Schema as text, and what the answer is when the step's schema describes it. */
    final case class Answer(schema: Answer.Schema, description: Option[Answer.Description]) derives CanEqual

    object Answer:
      type Schema = Schema.T
      object Schema extends Plugin.Value[String]

      type Description = Description.T
      object Description extends Plugin.Value[String]
