package com.histmersion
package domain.automation.models

import domain.automation.agents.ToolName
import domain.kernel.problem.Problems
import plugin.api.{AiCapabilities, AiHttp, AiMessage, AiStop, AiTool, AiTurn, AiUsage}
import util.nonempty.NonEmptyVector
import util.plugins.guard.AiCall

final class PluginModelClient(
    val ref: ModelRef,
    call: AiCall,
    http: AiHttp^,
    val features: Set[ModelClient.Feature]
) extends ModelClient:
  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
    call
      .turn(PluginModelClient.request(ref, request), http)
      .flatMap(_.left.map(failure => NonEmptyVector.one(PluginModelClients.problem(ref, failure))))
      .map(PluginModelClient.turn(ref, _))

object PluginModelClient:
  def model(ref: ModelRef): AiTurn.Request.Model = AiTurn.Request.Model.lift.carried(ref.model)

  def features(capabilities: AiCapabilities): Set[ModelClient.Feature] =
    Set(
      Option.when(capabilities.has(AiCapabilities.Feature.Tools))(ModelClient.Feature.Tools),
      Option.when(capabilities.has(AiCapabilities.Feature.IterationMarkers))(ModelClient.Feature.IterationMarkers)
    ).flatten

  def request(ref: ModelRef, request: ModelTurn.Request): AiTurn.Request =
    AiTurn.Request(
      model = model(ref),
      system = AiTurn.Request.System.lift.carried(request.system),
      messages = request.messages.map(message),
      tools = request.tools.map(tool),
      answer = Some(
        AiTurn.Request.Answer(
          AiTurn.Request.Answer.Schema.lift.carried(request.answer.schema),
          request.answer.description.map(AiTurn.Request.Answer.Description.lift.carried(_))
        )
      ),
      maxTokens = AiTurn.Request.MaxTokens.lift.carried(request.maxTokens),
      iteration = AiTurn.Request.Iteration.lift.carried(request.iteration),
      maxIterations = AiTurn.Request.MaxIterations.lift.carried(request.maxIterations)
    )

  private def message(entry: Message): AiMessage = entry match
    case Message.User(text)             => AiMessage.User(AiMessage.Text.lift.carried(text))
    case Message.Assistant(text, calls) =>
      AiMessage.Assistant(AiMessage.Text.lift.carried(text), calls.map(called))
    case Message.ToolResult(id, tool, output) =>
      AiMessage.ToolResult(
        AiTool.Call.Id.lift.carried(id),
        AiTool.Name.lift.carried(tool),
        AiMessage.Text.lift.carried(output)
      )

  private def called(call: Message.Call): AiTool.Call =
    AiTool.Call(
      AiTool.Call.Id.lift.carried(call.id),
      AiTool.Name.lift.carried(call.tool),
      AiTool.Call.Input.lift.carried(call.input)
    )

  private def tool(offered: ModelTurn.Offered): AiTool =
    AiTool(
      AiTool.Name.lift.carried(offered.name),
      AiTool.Description.lift.carried(offered.description),
      AiTool.InputSchema.lift.carried(offered.input)
    )

  private def turn(ref: ModelRef, answered: AiTurn): ModelTurn =
    ModelTurn(
      text = answered.text.map(Message.Text.lift.carried(_)),
      calls = answered.toolCalls.map(call =>
        Message.Call(
          Message.Call.Id.lift.carried(call.id),
          ToolName.lift.carried(call.tool),
          Message.Call.Input.lift.carried(call.input)
        )
      ),
      stop = answered.stop match
        case AiStop.EndTurn   => if answered.toolCalls.nonEmpty then ModelTurn.Stop.ToolUse else ModelTurn.Stop.EndTurn
        case AiStop.ToolUse   => ModelTurn.Stop.ToolUse
        case AiStop.MaxTokens => ModelTurn.Stop.MaxTokens
        case AiStop.Other     => ModelTurn.Stop.Other
      ,
      usage = answered.usage.map(usage),
      servedBy = answered.servedBy
        .filter(_.plain.trim.nonEmpty)
        .fold(ModelTurn.ServedBy.lift.carried(ref.model))(served => ModelTurn.ServedBy.lift.carried(served))
    )

  private[models] def usage(spent: AiUsage): Usage =
    Usage(
      input = Usage.Tokens.lift.carried(spent.input),
      output = Usage.Tokens.lift.carried(spent.output),
      cacheRead = Usage.Tokens.lift.carried(spent.cacheRead),
      cacheWrite = Usage.Tokens.lift.carried(spent.cacheWrite),
      reasoning = Usage.Tokens.lift.carried(spent.reasoning)
    )
