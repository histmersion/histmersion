package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.capability.Authority
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

final class Toolbox[+T <: AgentTool] private (offered: Vector[Toolbox.Bound[?]], val withheld: Vector[ToolName])
    extends Authority:
  def names: Vector[ToolName] = offered.map(_.name)

  def call(
      name: ToolName,
      arguments: AgentTool.Contribution.Arguments
  ): Either[Problems, AgentTool.Contribution.Answer] =
    offered.foldLeft(Toolbox.refused(name, offered = names, withheld = withheld)) { (answer, bound) =>
      if bound.name == name then bound.called(arguments) else answer
    }

object Toolbox:
  enum Refused extends Problem derives CanEqual:
    case NotOffered(name: ToolName, offered: Vector[ToolName])
    case Withheld(name: ToolName)

    def outcome: Outcome = Outcome.Refused

  final private class Bound[G <: AgentTool](
      contribution: AgentTool.Contribution { type Granting = G },
      step: AgentRun.Step
  ):
    def name: ToolName = contribution.name
    def called(arguments: AgentTool.Contribution.Arguments): Either[Problems, AgentTool.Contribution.Answer] =
      contribution.call(arguments)(using AgentTool.Grant[G](step))

  private def refused[A](name: ToolName, offered: Vector[ToolName], withheld: Vector[ToolName]): Either[Problems, A] =
    Left(
      NonEmptyVector.one(if withheld.contains(name) then Refused.Withheld(name) else Refused.NotOffered(name, offered))
    )

  private def bound(contribution: AgentTool.Contribution, step: AgentRun.Step): Bound[contribution.Granting] =
    Bound[contribution.Granting](contribution, step)

  private[agents] def lent[Ts <: Tuple, A](
      definition: AgentDefinition[Ts],
      contributed: Vector[AgentTool.Contribution],
      permitted: Set[AgentTool.Contribution.Read],
      step: AgentRun.Step
  )(work: Toolbox[AgentTool.All[Ts]] ?=> A): A =
    val chosen = definition.tools.flatMap(name => contributed.filter(_.name == name))
    val (allowed, withheld) = chosen.partition(_.reads.subsetOf(permitted))
    work(using Toolbox[AgentTool.All[Ts]](allowed.map(bound(_, step)), withheld.map(_.name)))
