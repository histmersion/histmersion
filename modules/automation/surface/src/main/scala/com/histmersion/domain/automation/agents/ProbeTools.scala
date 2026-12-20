package com.histmersion
package domain.automation.agents

import domain.automation.models.{Message, ModelTurn, ToolLoop}
import domain.automation.subjects.AgentRun
import domain.automation.workflows.Contributions
import domain.kernel.problem.Problems

import scala.caps.SharedCapability

final class ProbeTools[C^](contributions: Contributions[C]) extends ProbeTools.Lender:
  def lent[A](failed: Problems -> Message.Text)(work: (Vector[ModelTurn.Offered], ToolLoop.Runner^) => A): A =
    Toolbox.lent(AgentDefinition.Probe, contributions.tools, ProbeTools.reads, ProbeTools.step) {
      val toolbox = summon[Toolbox[AgentTool]]
      val offered = contributions.tools.foldLeft(Vector.empty[ModelTurn.Offered])((done, tool) =>
        if toolbox.names.contains(tool.name) then
          done :+ ModelTurn.Offered(tool.name, tool.description, tool.inputSchema)
        else done
      )
      work(
        offered,
        (called: Message.Call) =>
          toolbox
            .call(called.tool, AgentTool.Contribution.Arguments.lift.carried(called.input))
            .fold(failed, answer => Message.Text.lift.carried(answer))
      )
    }

object ProbeTools:
  trait Lender extends SharedCapability:
    def lent[A](failed: Problems -> Message.Text)(work: (Vector[ModelTurn.Offered], ToolLoop.Runner^) => A): A

  def reads: Set[AgentTool.Contribution.Read] = Set(AgentTool.Contribution.Read.Library)

  def step: AgentRun.Step = AgentRun.Step(AgentRun.Id("probe"), AgentRun.Step.Name("probe"))
