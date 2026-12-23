package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import domain.automation.workflows.Contributions
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

final class AgentGateway[C^](tokens: RunTokens, contributions: Contributions[C]):
  def listed(presented: RunToken.Offered, path: RunToken.Path): Either[Problems, Vector[AgentGateway.Listed]] =
    lending(presented, path) {
      val names = summon[Toolbox[AgentTool]].names
      contributions.tools
        .foldLeft(Vector.empty[AgentGateway.Listed])((listed, tool) =>
          if names.contains(tool.name) then listed :+ AgentGateway.Listed(tool.name, tool.description, tool.inputSchema)
          else listed
        )
        .sortBy(listed => names.indexOf(listed.name))
    }

  def called(
      presented: RunToken.Offered,
      path: RunToken.Path,
      name: ToolName,
      arguments: Contribution.Arguments
  ): Either[Problems, Contribution.Answer] =
    lending(presented, path)(summon[Toolbox[AgentTool]].call(name, arguments)).flatten

  private def lending[A](presented: RunToken.Offered, path: RunToken.Path)(
      work: Toolbox[AgentTool]^{C} ?=> A
  ): Either[Problems, A] =
    for
      current <- tokens.admitted(presented, path)
      definition <- contributions.definitions
        .find(_.name == current.definition)
        .toRight(NonEmptyVector.one(AgentGateway.Refused.Undefined(current.definition)))
    yield
      val offered = current.tools match
        case RunToken.Tools.Definition     => contributions.tools
        case RunToken.Tools.Offered(names) => contributions.tools.filter(tool => names.contains(tool.name))
      Toolbox.lent(definition, offered, current.reads, current.step)(work)

object AgentGateway:
  final case class Listed(name: ToolName, description: Contribution.Description, inputSchema: Contribution.Schema)

  enum Refused extends Problem derives CanEqual:
    case Undefined(definition: AgentDefinition.Name)

    def outcome: Outcome = Outcome.Refused
