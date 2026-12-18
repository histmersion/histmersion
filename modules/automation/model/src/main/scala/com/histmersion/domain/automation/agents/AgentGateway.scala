package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import domain.automation.workflows.Contributions
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

final class AgentGateway[C^](tokens: RunTokens, contributions: Contributions[C]):
  def listed(
      presented: RunToken.Offered,
      path: RunToken.Path,
      permitted: Set[Contribution.Read]
  ): Either[Problems, Vector[AgentGateway.Listed]] =
    lending(presented, path, permitted) {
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
      permitted: Set[Contribution.Read],
      name: ToolName,
      arguments: Contribution.Arguments
  ): Either[Problems, Contribution.Answer] =
    lending(presented, path, permitted)(summon[Toolbox[AgentTool]].call(name, arguments)).flatten

  private def lending[A](presented: RunToken.Offered, path: RunToken.Path, permitted: Set[Contribution.Read])(
      work: Toolbox[AgentTool]^{C} ?=> A
  ): Either[Problems, A] =
    for
      admission <- tokens.admitted(presented, path)
      current <- tokens.during(admission, admission.step)
      definition <- contributions.definitions
        .find(_.name == current.definition)
        .toRight(NonEmptyVector.one(AgentGateway.Refused.Undefined(current.definition)))
    yield Toolbox.lent(definition, contributions.tools, permitted, current.step)(work)

object AgentGateway:
  final case class Listed(name: ToolName, description: Contribution.Description, inputSchema: Contribution.Schema)

  enum Refused extends Problem derives CanEqual:
    case Undefined(definition: AgentDefinition.Name)

    def outcome: Outcome = Outcome.Refused
