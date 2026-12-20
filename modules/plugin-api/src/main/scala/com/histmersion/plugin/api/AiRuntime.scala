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

  /** Reads the person's plan behind this runtime: its usage windows and any refusal the provider states, through the
    * program its `commands` grant names, started through `run`. The host calls it when a run waits on a stale or
    * missing reading, on its schedule, or when a person asks, one read at a time per plan, and keeps what it answers as
    * the plan's readings. A read may spend one minimal model turn (Claude Code has no read that generates nothing). The
    * plan's own usage limit, reported in place of the windows, is a window whose kind is `usage_limit`. A runtime that
    * reads no plan answers `Unsupported`, the default.
    */
  def plan(request: AiRuntime.Plan.Request, run: AiRun^): Either[AiFailure, AiRuntime.Plan] =
    val _ = (request, run)
    Left(AiFailure.Unsupported(AiFailure.Reason("this runtime reads no plan")))

  /** Whether the person is signed in to the plan this runtime reads and spends, checked before a plan is read: the
    * program its `commands` grant names, started through `run`, or a file of the runtime's home looked up with
    * `run.exists`, never read. The host asks before each read of a plan, at most once per its poll interval, and reads
    * no plan while the login is missing. A login on an API key where the plan is wanted is missing. An answer the
    * runtime cannot read is a `Left`, which the host shows as an unknown login. A runtime that checks no login answers
    * `Unsupported`, the default.
    */
  def login(request: AiRuntime.Login.Request, run: AiRun^): Either[AiFailure, AiRuntime.Login] =
    val _ = (request, run)
    Left(AiFailure.Unsupported(AiFailure.Reason("this runtime checks no login")))

object AiRuntime:
  /** A runtime's login to the person's plan: present, with what the runtime said of it (`logged in (claude.ai, plan
    * max)`), or missing, with why and what the person does about it, each a complete sentence.
    */
  enum Login derives CanEqual:
    case Present(detail: AiFailure.Reason)
    case Missing(reason: AiFailure.Reason)

  object Login:
    /** The seconds the check may take before its program is killed. */
    final case class Request(timeout: Plugin.Failure.Seconds) derives CanEqual

  /** A plan as its runtime read it: each usage window, a refusal of ordinary use when the provider stated one, and the
    * plan's kind when it named one (`plus`, `prolite`).
    */
  final case class Plan(windows: Vector[Plan.Window], refusal: Option[Plan.Refusal], kind: Option[Plan.Kind])
      derives CanEqual

  object Plan:
    /** What the host asks of one read: the model a probe turn runs on (a read that spends nothing ignores it), the
      * output tokens that turn may write, and the seconds the read may take before its program is killed.
      */
    final case class Request(
        model: AiTurn.Request.Model,
        maxTokens: AiTurn.Request.MaxTokens,
        timeout: Plugin.Failure.Seconds
    ) derives CanEqual

    /** One window of a limit. `limit` names the limit (`claude`, `codex`, or a bucket of its own such as
      * `gpt-reserve`), `kind` the window (`five_hour`, `10080m`), `model` the model a bucket of its own covers, `used`
      * the percent of the window spent (0 to 100, above 100 when overspent), `resetsAt` when it starts again in seconds
      * since the epoch, absent when the provider did not say, and `state` whether the provider refuses calls against it
      * now.
      */
    final case class Window(
        limit: Window.Limit,
        kind: Window.Kind,
        model: Option[AiTurn.Request.Model],
        used: Window.Used,
        resetsAt: Option[AiFailure.EpochSeconds],
        state: Window.State
    ) derives CanEqual

    object Window:
      type Limit = Limit.T
      object Limit extends Plugin.Value[String]

      type Kind = Kind.T
      object Kind extends Plugin.Value[String]

      type Used = Used.T
      object Used extends Plugin.Value[Double]

      enum State derives CanEqual:
        case Allowed, Refused

    /** Ordinary use refused by the provider, in a complete sentence, and when the refusal ends, in seconds since the
      * epoch, when the provider said.
      */
    final case class Refusal(reason: AiFailure.Reason, until: Option[AiFailure.EpochSeconds]) derives CanEqual

    type Kind = Kind.T
    object Kind extends Plugin.Value[String]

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
