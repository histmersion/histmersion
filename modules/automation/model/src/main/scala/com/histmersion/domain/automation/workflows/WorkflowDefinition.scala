package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

trait WorkflowDefinition:
  def id: WorkflowDefinition.Id
  def version: WorkflowDefinition.Version
  def target: WorkflowDefinition.Target
  def presence: WorkflowDefinition.Presence = WorkflowDefinition.Presence.Required
  def roles: Vector[AgentRole]
  def description: WorkflowDefinition.Description
  def definitions: Vector[AgentDefinition[?]]

  final def allowedTools(role: AgentRole): Vector[ToolName] =
    definitions.filter(_.role == role).flatMap(_.tools).distinct

object WorkflowDefinition:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Version = Version.T
  object Version extends Newtype[Int, Pure]

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  enum Presence derives CanEqual:
    case Required, Optional

  enum Target(val name: Target.Name) derives CanEqual:
    case Source extends Target(Target.Name("source"))
    case Article extends Target(Target.Name("article"))
    case Goal extends Target(Target.Name("goal"))
    case Manager extends Target(Target.Name("manager"))

    def specification(target: RunJobs.Target, previous: RunJobs.Specification): RunJobs.Specification =
      val contextual = previous
        .modify(_.targetKind)
        .setTo(Some(RunJobs.TargetKind.lift.carried(name)))
        .modify(_.citekey)
        .setTo(None)
      this match
        case Source            => contextual.modify(_.citekey).setTo(Some(RunJobs.Citekey.lift.carried(target)))
        case Goal              => contextual.modify(_.goal).setTo(Some(RunJobs.Goal.lift.carried(target)))
        case Article | Manager => contextual

  object Target:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
