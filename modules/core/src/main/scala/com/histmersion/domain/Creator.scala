package com.histmersion
package domain

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match

import Creator.{Agent, Definition, Facts, LanguageModel, Part, Plugin, Provider, Surface, Workflow}
import Creator.Facts.{Job, Stored}

enum Creator derives CanEqual:
  case Manual(surface: Part[Surface])
  case Automated(plugin: Part[Plugin.Name], workflow: Part[Workflow.Name], agent: Part[Agent], surface: Part[Surface])
  case Unattributed(surface: Surface)
  case Unknown(facts: Facts)

object Creator:

  enum Surface derives CanEqual:
    case Rest, Mcp, Cli, Web, Internal

  enum Part[+A] derives CanEqual:
    case Known(name: A)
    case Unknown

  enum Agent derives CanEqual:
    case Model(definition: Definition.Name, provider: Provider.Name, model: LanguageModel.Name)
    case RunModels(definition: Option[Definition.Name])
    case Code

  enum Facts derives CanEqual:
    case Unrecorded(job: Option[Job])
    case Unreadable(stored: Stored)

  object Facts:
    type Job = Job.T
    object Job extends Newtype[String, Pure]
    type Stored = Stored.T
    object Stored extends Newtype[String, Pure]

  type NameRule = Match["[a-z][a-z0-9_-]*"]
  type ModelRule = Match["[A-Za-z0-9][A-Za-z0-9._:/@+-]*"]

  object Plugin:
    type Name = Name.T
    object Name extends Newtype[String, NameRule]:
      def from[R](raw: R)(using RefinedType.Mirror[R]): Either[Newtype.Refusal, Name] = checked(s"$raw")

  object Workflow:
    type Name = Name.T
    object Name extends Newtype[String, NameRule]:
      def from[R](raw: R)(using RefinedType.Mirror[R]): Either[Newtype.Refusal, Name] = checked(s"$raw")

  object Definition:
    type Name = Name.T
    object Name extends Newtype[String, NameRule]:
      def from[R](raw: R)(using RefinedType.Mirror[R]): Either[Newtype.Refusal, Name] = checked(s"$raw")

  object Provider:
    type Name = Name.T
    object Name extends Newtype[String, NameRule]:
      def from[R](raw: R)(using RefinedType.Mirror[R]): Either[Newtype.Refusal, Name] = checked(s"$raw")

  object LanguageModel:
    type Name = Name.T
    object Name extends Newtype[String, ModelRule]:
      def from[R](raw: R)(using RefinedType.Mirror[R]): Either[Newtype.Refusal, Name] = checked(s"$raw")

  enum New derives CanEqual:
    case Manual(surface: Surface)
    case Automated(plugin: Plugin.Name, workflow: Workflow.Name, agent: Agent, surface: Surface)
    case Unattributed(surface: Surface)
    case FromBundle

  extension (creator: New)
    def stored: Creator = creator match
      case New.Manual(surface)                             => Manual(Part.Known(surface))
      case New.Automated(plugin, workflow, agent, surface) =>
        Automated(Part.Known(plugin), Part.Known(workflow), Part.Known(agent), Part.Known(surface))
      case New.Unattributed(surface) => Unattributed(surface)
      case New.FromBundle            => unrecorded

    def actor: Actor = creator match
      case New.Manual(_) | New.Unattributed(_) | New.FromBundle => Actor.Person
      case New.Automated(_, _, _, _)                            => Actor.Agents

  def code(plugin: Plugin.Name, workflow: Workflow.Name): New =
    New.Automated(plugin, workflow, Agent.Code, Surface.Internal)

  val unrecorded: Creator = Unknown(Facts.Unrecorded(None))

  final case class Recorded(
      kind: Recorded.Kind,
      surface: Option[Recorded.Surface],
      plugin: Option[Recorded.Plugin],
      workflow: Option[Recorded.Workflow],
      agent: Option[Recorded.Agent],
      job: Option[Recorded.Job]
  )

  object Recorded:
    final case class Agent(
        kind: Agent.Runner,
        definition: Option[Agent.Definition],
        provider: Option[Agent.Provider],
        model: Option[Agent.Model]
    )

    object Agent:
      type Runner = Runner.T
      object Runner extends Newtype[String, Pure]
      type Definition = Definition.T
      object Definition extends Newtype[String, Pure]
      type Provider = Provider.T
      object Provider extends Newtype[String, Pure]
      type Model = Model.T
      object Model extends Newtype[String, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]
    type Surface = Surface.T
    object Surface extends Newtype[String, Pure]
    type Plugin = Plugin.T
    object Plugin extends Newtype[String, Pure]
    type Workflow = Workflow.T
    object Workflow extends Newtype[String, Pure]
    type Job = Job.T
    object Job extends Newtype[String, Pure]
    type At = At.T
    object At extends Newtype[String, Pure]
