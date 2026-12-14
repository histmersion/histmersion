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

    def outcome: Outcome = Outcome.Usage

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
    WireProblem(WireProblem.Group("creator"), problemCase, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[RequestedCreator] def of(text: String): Line = carry(text)
