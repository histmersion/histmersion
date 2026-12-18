package com.histmersion
package domain.automation.agents

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum AgentRole(val name: AgentRole.Name) derives CanEqual:
  case Extractor extends AgentRole(AgentRole.Name("extractor"))
  case Reviewer extends AgentRole(AgentRole.Name("reviewer"))
  case ColdReader extends AgentRole(AgentRole.Name("cold-reader"))
  case Skeptic extends AgentRole(AgentRole.Name("skeptic"))
  case Fixer extends AgentRole(AgentRole.Name("fixer"))
  case Planner extends AgentRole(AgentRole.Name("planner"))
  case Writer extends AgentRole(AgentRole.Name("writer"))
  case Probe extends AgentRole(AgentRole.Name("probe"))

object AgentRole:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[automation] def written(raw: String): Name = carry(raw)

  def named(name: Name): Option[AgentRole] = values.find(_.name == name)
