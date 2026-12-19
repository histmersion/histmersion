package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentRole
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class ModelSettings(
    chains: Map[AgentRole, Either[Problems, Chain]],
    fallthrough: Map[AgentRole, Chain.Fallthrough],
    allowances: Vector[ModelSettings.Saved]
):
  def chain(role: AgentRole, defaults: ModelSettings.Defaults): ModelSettings.InEffect[Either[Problems, Chain]] =
    chains.get(role) match
      case Some(saved) => ModelSettings.InEffect(saved, ModelSettings.Source.Saved)
      case None        =>
        ModelSettings.InEffect(defaults.chains.getOrElse(role, Right(Chain.empty)), ModelSettings.Source.Config)

  def fallthroughOf(role: AgentRole, defaults: ModelSettings.Defaults): ModelSettings.InEffect[Chain.Fallthrough] =
    fallthrough.get(role) match
      case Some(saved) => ModelSettings.InEffect(saved, ModelSettings.Source.Saved)
      case None        =>
        ModelSettings.InEffect(
          if defaults.fallthrough.contains(role) then Chain.Fallthrough.Allowed else Chain.Fallthrough.Refused,
          ModelSettings.Source.Config
        )

  def allowancesIn(defaults: ModelSettings.Defaults): Vector[ModelSettings.InEffect[ModelSettings.Saved]] =
    val savedTargets = allowances.map(_.target).toSet
    val configured = defaults.allowances.toOption.toVector.flatten
      .map(allowance => ModelSettings.Saved(allowance.target.wire, Right(allowance)))
      .filterNot(saved => savedTargets.contains(saved.target))
      .map(ModelSettings.InEffect(_, ModelSettings.Source.Config))
    configured ++ allowances.map(ModelSettings.InEffect(_, ModelSettings.Source.Saved))

object ModelSettings:
  def none: ModelSettings = ModelSettings(Map.empty, Map.empty, Vector.empty)

  final case class Saved(target: Allowance.Target.Wire, read: Either[Problems, Allowance])

  enum Source derives CanEqual:
    case Config, Saved

  final case class InEffect[A](value: A, source: Source) derives CanEqual

  final case class Defaults(
      chains: Map[AgentRole, Either[Problems, Chain]],
      fallthrough: Set[AgentRole],
      allowances: Either[Problems, Vector[Allowance]],
      prices: Either[Problems, Map[ModelRef.Model, Price]]
  )

  enum Reset derives CanEqual:
    case Removed, Unchanged

  type Fallthrough = Fallthrough.T
  object Fallthrough extends Newtype[String, Pure]:
    def roles(spec: Fallthrough): Set[AgentRole] =
      unwrap(spec)
        .split(',')
        .toVector
        .map(_.trim.toLowerCase(Locale.ROOT))
        .filter(_.nonEmpty)
        .flatMap(word => AgentRole.named(AgentRole.Name.written(word)))
        .toSet
