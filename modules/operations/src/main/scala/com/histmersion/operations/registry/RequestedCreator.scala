package com.histmersion
package operations.registry

import api.kernel.creator.Creation
import api.kernel.operation.Surface
import api.kernel.problem.Problem as WireProblem
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

object RequestedCreator:
  enum Field derives CanEqual:
    case Plugin, Workflow

    private[RequestedCreator] def word: String = this match
      case Plugin   => "plugin"
      case Workflow => "workflow"

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(field: Field)
    case Malformed(newtype: Newtype.Name)
    case PartialAgent
    case Unreadable

    def outcome: Outcome = Outcome.Usage

  def of(caller: Caller): Either[Problems, Creator] =
    read(caller.requested.createdBy, caller.requested.via, caller.surface)

  def of(caller: Caller, asked: Creation.Requested): Either[Problems, Creator] =
    val stated = asked.over(caller.requested)
    read(stated.createdBy, stated.via, caller.surface)

  def creation(creator: Creator): Creation = creator match
    case Creator.Manual(surface) =>
      Creation(
        kind = Creation.Kind.Manual,
        surface = known(surface).map(creation),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Automated(plugin, workflow, agent, surface) =>
      Creation(
        kind = Creation.Kind.Automated,
        surface = known(surface).map(creation),
        plugin = known(plugin).map(Creation.Plugin.lift.carried(_)),
        workflow = known(workflow).map(Creation.Workflow.lift.carried(_)),
        agent = known(agent).map(creation),
        job = None
      )
    case Creator.Unattributed(surface) =>
      Creation(
        kind = Creation.Kind.Unattributed,
        surface = Some(creation(surface)),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Unknown(job) =>
      Creation(
        kind = Creation.Kind.Unknown,
        surface = None,
        plugin = None,
        workflow = None,
        agent = None,
        job = job.map(Creation.Job.lift.carried(_))
      )

  private def known[A](part: Creator.Part[A]): Option[A] = part match
    case Creator.Part.Known(name) => Some(name)
    case Creator.Part.Unrecorded  => None

  private def creation(agent: Creator.Agent): Creation.Agent = agent match
    case Creator.Agent.Model(definition, provider, model) =>
      Creation.Agent(
        kind = Creation.Agent.Runner.Model,
        definition = Some(Creation.Definition.lift.carried(definition)),
        provider = Some(Creation.Provider.lift.carried(provider)),
        model = Some(Creation.Model.lift.carried(model))
      )
    case Creator.Agent.RunModels(definition) =>
      Creation.Agent(
        kind = Creation.Agent.Runner.Model,
        definition = definition.map(Creation.Definition.lift.carried(_)),
        provider = None,
        model = None
      )
    case Creator.Agent.Code =>
      Creation.Agent(kind = Creation.Agent.Runner.Code, definition = None, provider = None, model = None)

  private def creation(surface: Creator.Surface): Creation.Surface = surface match
    case Creator.Surface.Rest     => Creation.Surface.Rest
    case Creator.Surface.Mcp      => Creation.Surface.Mcp
    case Creator.Surface.Cli      => Creation.Surface.Cli
    case Creator.Surface.Web      => Creation.Surface.Web
    case Creator.Surface.Internal => Creation.Surface.Internal

  def read(by: Option[Creation.By], via: Option[Creation.Via], surface: Surface): Either[Problems, Creator] =
    val actual = surface match
      case Surface.Mcp  => Creator.Surface.Mcp
      case Surface.Cli  => Creator.Surface.Cli
      case Surface.Rest =>
        via match
          case Some(Creation.Via.Cli)         => Creator.Surface.Cli
          case Some(Creation.Via.Web)         => Creator.Surface.Web
          case Some(Creation.Via.Rest) | None => Creator.Surface.Rest
    by match
      case None =>
        Right(if surface == Surface.Rest && via.nonEmpty then Creator.Manual(Creator.Part.Known(actual))
        else Creator.Unattributed(actual))
      case Some(named) =>
        val plugin = required(named.plugin, Field.Plugin)(value => Creator.Plugin.lift.parsed(value))
        val workflow = required(named.workflow, Field.Workflow)(value => Creator.Workflow.lift.parsed(value))
        val agent = agentOf(named)
        val problems =
          Vector(plugin.left.toOption, workflow.left.toOption, agent.left.toOption).flatten.flatMap(_.toVector)
        NonEmptyVector.from(problems) match
          case Some(refused) => Left(refused)
          case None          =>
            for
              owner <- plugin
              flow <- workflow
              runner <- agent
            yield Creator.Automated(
              Creator.Part.Known(owner),
              Creator.Part.Known(flow),
              Creator.Part.Known(runner),
              Creator.Part.Known(actual)
            )

  private def required[A, B](value: Option[A], field: Field)(parse: A => Either[Refusal[B], B]): Either[Problems, B] =
    value.toRight(NonEmptyVector.one(Problem.Missing(field))).flatMap(value => parse(value).left.map(refused))

  private def refused[A](refusal: Refusal[A]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  private def agentOf(by: Creation.By): Either[Problems, Creator.Agent] =
    (by.agentDefinition, by.provider, by.model) match
      case (None, None, None)                              => Right(Creator.Agent.Code)
      case (Some(definition), Some(provider), Some(model)) =>
        val named = Creator.Definition.lift.parsed(definition).left.map(refused)
        val served = Creator.Provider.lift.parsed(provider).left.map(refused)
        val used = Creator.LanguageModel.lift.parsed(model).left.map(refused)
        val problems = Vector(named.left.toOption, served.left.toOption, used.left.toOption).flatten.flatMap(_.toVector)
        NonEmptyVector.from(problems) match
          case Some(problems) => Left(problems)
          case None           =>
            for definition <- named; provider <- served; model <- used
            yield Creator.Agent.Model(definition, provider, model)
      case _ => Left(NonEmptyVector.one(Problem.PartialAgent))

  def wire(problem: Problem): WireProblem =
    val (problemCase, line) = problem match
      case Problem.Missing(field)     => (WireProblem.Case("Missing"), Line.of(s"createdBy requires ${field.word}"))
      case Problem.Malformed(newtype) =>
        (WireProblem.Case("Malformed"), Line.of(s"createdBy has an invalid ${newtype.text}"))
      case Problem.PartialAgent =>
        (
          WireProblem.Case("PartialAgent"),
          Line.of("createdBy agentDefinition, provider and model must be supplied together")
        )
      case Problem.Unreadable =>
        (
          WireProblem.Case("Unreadable"),
          Line.of(s"the ${Creation.Requested.header} header must be a JSON object of createdBy and via")
        )
    WireProblem(WireProblem.Group("creator"), problemCase, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[RequestedCreator] def of(text: String): Line = carry(text)
