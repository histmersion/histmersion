package com.histmersion
package domain.automation.workflows

import com.histmersion.domain.automation.agents.{Halt, OutputComparison, RunCtx}
import com.histmersion.domain.automation.{AgentRole, TargetKind}
import com.histmersion.domain.automation.Pipeline
import com.histmersion.domain.Creator
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit

trait WorkflowDefinition:
  def id: WorkflowId
  def contributor: Creator.Plugin.Name

  def creator(agent: Creator.Agent): Creator.New =
    Creator.New.Automated(contributor, id.creatorName, agent, Creator.Surface.Internal)

  def stepDefinitions: List[Creator.Definition.Name]

  def runAgent: Creator.Agent = WorkflowDefinition.runAgentOf(stepDefinitions)

  def version: Pipeline.Version
  def target: TargetKind
  def roles: List[AgentRole]
  def describe: WorkflowDefinition.Description

  def allowedTools(role: AgentRole): Set[ToolName]

  def run(run: RunCtx)(using WritePermit)(using Creator.New): Either[Halt, WorkflowDefinition.Summary]

  def outputs: OutputComparison = OutputComparison.none

object WorkflowDefinition:
  def runAgentOf(definitions: List[Creator.Definition.Name]): Creator.Agent = definitions.distinct match
    case Nil        => Creator.Agent.Code
    case one :: Nil => Creator.Agent.RunModels(Some(one))
    case _          => Creator.Agent.RunModels(None)

  type Description = Description.T
  object Description extends Newtype[String, Pure]
  export PipelineDef.Summary
