package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentRole
import domain.kernel.problem.{Problem as KernelProblem, Problems}

final case class ProviderStanding(providers: Vector[ProviderStanding.Entry], roles: Vector[ProviderStanding.Role])
    derives CanEqual:
  def use: ProviderStanding.Use =
    if roles.exists(_.state != ProviderStanding.Role.State.Unusable) then ProviderStanding.Use.SomeUsable
    else ProviderStanding.Use.NoneUsable

object ProviderStanding:
  enum Use derives CanEqual:
    case SomeUsable, NoneUsable

  enum State derives CanEqual:
    case On, Off

  final case class Entry(
      name: ModelRef.Provider,
      plugin: ModelClients.PluginName,
      title: ModelClients.Title,
      state: State
  ) derives CanEqual

  enum NotReady derives CanEqual:
    case Off(plugin: ModelClients.PluginName)
    case NotSignedIn
    case Unready(problems: Vector[KernelProblem])
    case Exhausted(problems: Vector[KernelProblem])
    case PlanOnly

  final case class Passed(model: ModelRef, why: NotReady) derives CanEqual

  final case class Role(role: AgentRole, state: Role.State, model: Option[ModelRef], passed: Vector[Passed])
      derives CanEqual

  object Role:
    enum State derives CanEqual:
      case Runs, Waits, Unusable

  def inUse: Vector[AgentRole] = AgentRole.values.toVector.filterNot(_ == AgentRole.Probe)

  def of(
      providers: Vector[ModelClients.Provider],
      viewed: Vector[(AgentRole, Either[Problems, Chain.Choice])]
  ): ProviderStanding =
    ProviderStanding(
      providers
        .map(provider =>
          Entry(
            provider.name,
            provider.plugin,
            provider.title,
            provider.state match
              case ModelClients.State.Registered  => State.On
              case ModelClients.State.SwitchedOff => State.Off
          )
        )
        .sortBy(_.name),
      viewed.map((role, choice) => standing(role, choice))
    )

  def standing(role: AgentRole, viewed: Either[Problems, Chain.Choice]): Role = viewed match
    case Left(_)                                        => Role(role, Role.State.Unusable, None, Vector.empty)
    case Right(Chain.Choice.Picked(model, passed))      => Role(role, Role.State.Runs, Some(model), passed.map(read))
    case Right(Chain.Choice.Unusable(passed))           => Role(role, Role.State.Unusable, None, passed.map(read))
    case Right(Chain.Choice.Exhausted(passed, _, _, _)) => Role(role, Role.State.Waits, None, passed.map(read))

  def read(passed: Chain.Passed): Passed =
    Passed(
      passed.model,
      passed.why match
        case Chain.Why.Unready(problems)     => notReady(problems)
        case Chain.Why.Unavailable(problems) => notReady(problems)
        case Chain.Why.Exhausted(problems)   => NotReady.Exhausted(problems.toVector)
        case Chain.Why.PlanOnly              => NotReady.PlanOnly
    )

  private def notReady(problems: Problems): NotReady =
    val found = problems.toVector
    found
      .collectFirst { case ModelClients.Problem.SwitchedOff(_, plugin) => NotReady.Off(plugin) }
      .orElse(found.collectFirst { case ModelPicker.Problem.NoLogin(_, _, _) => NotReady.NotSignedIn })
      .getOrElse(NotReady.Unready(found))
