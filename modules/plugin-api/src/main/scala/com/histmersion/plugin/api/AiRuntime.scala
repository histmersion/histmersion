package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** A command-line AI runtime: the person's own CLI runs one whole agent step, its own tool loop included, with the
  * host's agent MCP endpoint as its only tool server. It registers among the AI providers; the host calls [[step]] for
  * it instead of `turn`, once per step attempt, and lends [[AiRun]] for that step only. Called from many runs at once:
  * keep no state between calls.
  */
trait AiRuntime extends AiProvider:
  /** One step: the program its `commands` grant names, started through `run`, and what it printed read back. A failure
    * to start, an overrun or the plan's own limit is a `Left`; a step that ran but did not answer is a
    * [[AiRuntime.Ran]] whose [[AiRuntime.Finish]] says why.
    */
  def step(request: AiRuntime.Step, run: AiRun^): Either[AiFailure, AiRuntime.Ran]

  override def turn(request: AiTurn.Request, http: AiHttp^): Either[AiFailure, AiTurn] =
    val _ = (request, http)
    Left(AiFailure.Unsupported(AiFailure.Reason("a command-line runtime runs whole steps, not single model calls")))

object AiRuntime:
  /** One agent step. `model` is the id after the provider's prefix; `system` the role's prompt, for a runtime with no
    * generated tree for `role`; `prompt` the step's user message, which carries the untrusted data and goes on the
    * program's standard input. `answer` is the JSON Schema the final answer must match, as the host renders it (with
    * its `$schema` marker). `maxTurns` bounds the model calls of the step's own loop. `offered` are the agent tools
    * this step may call, `known` every agent tool, so the runtime can withhold the rest outright; `builtins` the
    * runtime's own tools a role keeps (web search for a web role). `mcp` is absent when the step offers no tool.
    */
  final case class Step(
      model: AiTurn.Request.Model,
      system: AiTurn.Request.System,
      prompt: AiMessage.Text,
      answer: AiTurn.Request.Answer,
      maxTokens: AiTurn.Request.MaxTokens,
      maxTurns: AiTurn.Request.MaxIterations,
      role: Option[Step.Role],
      offered: Vector[AiTool.Name],
      known: Vector[AiTool.Name],
      builtins: Vector[Step.Builtin],
      mcp: Option[Step.Mcp],
      quota: Option[Http.Url]
  ) derives CanEqual

  object Step:
    /** The role's name in the generated runtime trees: `article-skeptic`. */
    type Role = Role.T
    object Role extends Plugin.Value[String]

    /** A tool of the runtime's own: `WebSearch`. */
    type Builtin = Builtin.T
    object Builtin extends Plugin.Value[String]

    /** The step's MCP server: its name as the tools are prefixed with it, its URL, and the step's run token, a
      * credential valid for this step only, which the runtime hands to its program and never logs.
      */
    final case class Mcp(server: Mcp.Server, url: Http.Url, token: Mcp.Token) derives CanEqual

    object Mcp:
      type Server = Server.T
      object Server extends Plugin.Value[String]

      type Token = Token.T
      object Token extends Plugin.Value[String]

  /** What the step's program printed: the conversation after the prompt (its tool calls and their results in order),
    * the answer as JSON text when it gave one, its last text, why it finished, how many turns it took, the tokens of
    * each model that served it (the most output first) and their sum.
    */
  final case class Ran(
      conversation: Vector[AiMessage],
      answer: Option[Ran.Answer],
      said: Option[AiTurn.Text],
      finish: Finish,
      turns: Ran.Turns,
      served: Vector[Ran.Served],
      usage: AiUsage
  ) derives CanEqual

  object Ran:
    type Answer = Answer.T
    object Answer extends Plugin.Value[String]

    type Turns = Turns.T
    object Turns extends Plugin.Value[Int]

    final case class Served(model: AiTurn.ServedBy, usage: AiUsage) derives CanEqual

  enum Finish derives CanEqual:
    /** The program answered and ended its turn. */
    case Answered

    /** The step's `maxTurns` ran out before an answer. */
    case TurnLimit

    /** The runtime's own spending bound ran out. */
    case BudgetLimit

    /** The program stopped with an error: what it said, a complete sentence. */
    case Failed(reason: AiFailure.Reason)
