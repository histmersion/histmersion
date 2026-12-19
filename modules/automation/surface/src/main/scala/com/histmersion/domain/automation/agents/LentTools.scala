package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import operations.registry.{Mcp, ToolInput}
import util.http.Header
import util.nonempty.NonEmptyVector

final class LentTools[C^](gateway: AgentGateway[C]) extends Mcp.Gate:
  def listed(asked: Mcp.Gate.Asked): Either[Problems, Vector[Mcp.Gate.Offered]] =
    for
      (offered, path) <- LentTools.admitted(asked)
      tools <- gateway.listed(offered, path)
    yield tools.map(tool =>
      Mcp.Gate.Offered(
        name = Mcp.Gate.Name.lift.carried(tool.name),
        description = Mcp.Gate.Description.lift.carried(tool.description),
        input = ToolInput.lift.carried(tool.inputSchema)
      )
    )

  def called(
      asked: Mcp.Gate.Asked,
      name: Mcp.Gate.Name,
      arguments: Mcp.Gate.Arguments
  ): Either[Problems, Mcp.Gate.Reply] =
    for
      (offered, path) <- LentTools.admitted(asked)
      answer <- gateway.called(
        offered,
        path,
        ToolName.lift.carried(name),
        Contribution.Arguments.lift.carried(arguments)
      )
    yield Mcp.Gate.Reply.lift.carried(answer)

object LentTools:
  enum Problem extends KernelProblem derives CanEqual:
    case Unrouted

    def outcome: Outcome = Outcome.NotFound

  private def admitted(asked: Mcp.Gate.Asked): Either[Problems, (RunToken.Offered, RunToken.Path)] =
    for
      offered <- asked.authorization
        .flatMap(authorization => RunToken.Text.presented(Header.Value.lift.carried(authorization)))
        .map(RunToken.Offered.bearer)
        .toRight(NonEmptyVector.one(RunToken.Refused.Unauthenticated))
      path <- asked.below match
        case Vector()        => Right(RunToken.Path.Shared)
        case Vector(segment) => Right(RunToken.Path.Agent(AgentDefinition.Name.lift.carried(segment)))
        case _               => Left(NonEmptyVector.one(Problem.Unrouted))
    yield (offered, path)
