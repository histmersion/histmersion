package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

trait Toolbox[+T <: AgentTool]:
  def names: Vector[ToolName]
  def withheld: Vector[ToolName]
  def call(name: ToolName, arguments: AgentTool.Contribution.Arguments): Either[Problems, AgentTool.Contribution.Answer]

object Toolbox:
  enum Refused extends Problem derives CanEqual:
    case NotOffered(name: ToolName, offered: Vector[ToolName])
    case Withheld(name: ToolName)

    def outcome: Outcome = Outcome.Refused

  private def refused[A](name: ToolName, offered: Vector[ToolName], withheld: Vector[ToolName]): Either[Problems, A] =
    Left(
      NonEmptyVector.one(if withheld.contains(name) then Refused.Withheld(name) else Refused.NotOffered(name, offered))
    )

  private[agents] def lent[C^, Ts <: Tuple, A](
      definition: AgentDefinition[Ts],
      contributed: Vector[AgentTool.Contribution^{C}],
      permitted: Set[AgentTool.Contribution.Read],
      step: AgentRun.Step
  )(work: Toolbox[AgentTool.All[Ts]]^{C} ?=> A): A =
    val reads = contributed.map(contribution => contribution.name -> contribution.reads).toMap
    val chosen = definition.tools.filter(reads.contains)
    val (allowed, refusedReads) = chosen.partition(name => reads.get(name).exists(_.subsetOf(permitted)))
    val toolbox = new Toolbox[AgentTool.All[Ts]]:
      val names: Vector[ToolName] = allowed
      val withheld: Vector[ToolName] = refusedReads
      def call(
          name: ToolName,
          arguments: AgentTool.Contribution.Arguments
      ): Either[Problems, AgentTool.Contribution.Answer] =
        contributed.foldLeft(refused[AgentTool.Contribution.Answer](name, offered = allowed, withheld = refusedReads)) {
          (answer, contribution) =>
            if contribution.name == name && allowed.contains(name) then
              contribution.call(arguments)(using AgentTool.Grant[contribution.Granting](step))
            else answer
        }
    work(using toolbox)
