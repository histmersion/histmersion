package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait WorkflowDefinition:
  def id: WorkflowDefinition.Id
  def version: WorkflowDefinition.Version
  def target: WorkflowDefinition.Target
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

  enum Target(val name: Target.Name) derives CanEqual:
    case Source extends Target(Target.Name("source"))
    case Article extends Target(Target.Name("article"))
    case Goal extends Target(Target.Name("goal"))
    case Manager extends Target(Target.Name("manager"))

  object Target:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
