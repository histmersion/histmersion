package com.histmersion
package domain.automation.models

import domain.automation.agents.ToolName
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.http.SecretHeader
import plugin.api.{AiMessage, AiRuntime, AiTool, AiTurn, Http}
import util.http.Header
import util.nonempty.NonEmptyVector
import util.plugins.PluginSet
import util.plugins.guard.{AiCall, GrantedAiRun}
import util.storage.{Files, Location}

import io.github.iltotore.iron.constraint.any.Pure

final class PluginStepClient(
    val ref: ModelRef,
    call: AiCall,
    access: PluginSet.Access,
    runtimes: PluginModelClients.Runtimes,
    progress: ModelClient.Progress
) extends StepClient:
  def this(ref: ModelRef, call: AiCall, access: PluginSet.Access, runtimes: PluginModelClients.Runtimes) =
    this(ref, call, access, runtimes, ModelClient.Progress.silent)

  override def observing(next: ModelClient.Progress): StepClient = PluginStepClient(ref, call, access, runtimes, next)
  def features: Set[ModelClient.Feature] = Set.empty

  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
    val _ = request
    Left(NonEmptyVector.one(ModelClients.Problem.Failed(ref, PluginStepClient.wholeSteps)))

  def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
    progress.beat()
    Files.existing(Location.AgentHomes, runtimes.trees) match
      case Right(trees) => stepIn(trees, request)
      case Left(_)      => stepIn(Files.inMemory(Location.AgentHomes), request)

  private def stepIn(trees: Files^, request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
    GrantedAiRun
      .lent(
        access.grants,
        access.settings,
        runtimes.launcher,
        trees,
        runtimes.home,
        runtimes.bounds,
        runtimes.codex.held,
        new GrantedAiRun.Progress:
          def beat(): Unit = progress.beat()
      )(run => call.step(PluginStepClient.request(ref, request), run))
      .flatten
      .flatMap(_.left.map(failure => NonEmptyVector.one(PluginModelClients.problem(ref, failure))))
      .map(PluginStepClient.ran(ref, _))

object PluginStepClient:
  private object Transport extends Newtype[String, Pure]:
    private[PluginStepClient] def of(text: String): T = carry(text)

  def wholeSteps: ModelClients.Failure =
    ModelClients.Failure.Unsupported(
      ModelClients.Reason("a command-line runtime runs whole steps, not single model calls")
    )

  def request(ref: ModelRef, request: ModelStep.Request): AiRuntime.Step =
    AiRuntime.Step(
      model = PluginModelClient.model(ref),
      system = AiTurn.Request.System.lift.carried(request.system),
      prompt = AiMessage.Text.lift.carried(request.prompt),
      answer = AiTurn.Request.Answer(
        AiTurn.Request.Answer.Schema.lift.carried(request.answer.schema),
        request.answer.description.map(AiTurn.Request.Answer.Description.lift.carried(_))
      ),
      maxTokens = AiTurn.Request.MaxTokens.lift.carried(request.maxTokens),
      maxTurns = AiTurn.Request.MaxIterations.lift.carried(request.maxIterations),
      role = request.step.role.map(AiRuntime.Step.Role.lift.carried(_)),
      offered = request.offered.map(AiTool.Name.lift.carried(_)),
      known = request.step.known.map(AiTool.Name.lift.carried(_)),
      builtins = request.step.builtins.map(AiRuntime.Step.Builtin.lift.carried(_)),
      mcp = request.step.grant.map(grant =>
        val authorization = SecretHeader.revealed(
          Header.Name("Authorization"),
          grant.token.map(token => Header.Value.bearer(Header.Value.lift.carried(token)))
        )
        AiRuntime.Step.Mcp(
          AiRuntime.Step.Mcp.Server.lift.carried(grant.server),
          Http.Url.lift.carried(grant.url),
          AiRuntime.Step.Mcp.Token.lift.carried(Transport.of(authorization.value.stripPrefix("Bearer ")))
        )
      ),
      quota = request.step.quota.map(Http.Url.lift.carried(_))
    )

  def ran(ref: ModelRef, ran: AiRuntime.Ran): ModelStep.Ran =
    val usage = PluginModelClient.usage(ran.usage)
    ModelStep.Ran(
      history = ran.conversation.map(message),
      answer = ran.answer.map(Message.Text.lift.carried(_)),
      said = ran.said.map(Message.Text.lift.carried(_)),
      finish = ran.finish match
        case AiRuntime.Finish.Answered       => ModelStep.Finish.Answered
        case AiRuntime.Finish.TurnLimit      => ModelStep.Finish.TurnLimit
        case AiRuntime.Finish.BudgetLimit    => ModelStep.Finish.BudgetLimit
        case AiRuntime.Finish.Failed(reason) => ModelStep.Finish.Failed(ToolLoop.Reason.lift.carried(reason))
      ,
      turns = ToolLoop.Iteration.lift.carried(ran.turns),
      calls =
        if ran.served.isEmpty then Vector(ToolLoop.Call(ModelTurn.ServedBy.lift.carried(ref.model), usage))
        else
          ran.served.map(served =>
            ToolLoop.Call(ModelTurn.ServedBy.lift.carried(served.model), PluginModelClient.usage(served.usage))
          )
      ,
      usage = usage
    )

  private def message(said: AiMessage): Message = said match
    case AiMessage.User(text)             => Message.User(Message.Text.lift.carried(text))
    case AiMessage.Assistant(text, calls) =>
      Message.Assistant(
        Message.Text.lift.carried(text),
        calls.map(call =>
          Message.Call(
            Message.Call.Id.lift.carried(call.id),
            ToolName.lift.carried(call.tool),
            Message.Call.Input.lift.carried(call.input)
          )
        )
      )
    case AiMessage.ToolResult(id, tool, output) =>
      Message.ToolResult(
        Message.Call.Id.lift.carried(id),
        ToolName.lift.carried(tool),
        Message.Text.lift.carried(output)
      )
