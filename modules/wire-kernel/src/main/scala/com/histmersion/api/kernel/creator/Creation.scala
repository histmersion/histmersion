package com.histmersion
package api.kernel.creator

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Creation(
    kind: Creation.Kind,
    surface: Option[Creation.Surface],
    plugin: Option[Creation.Plugin],
    workflow: Option[Creation.Workflow],
    agent: Option[Creation.Agent],
    job: Option[Creation.Job]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Creation:
  export Request.{By, Requested}

  object Request:
    import kernel.boundary.json.WireConfig.Strict.given

    final case class By(
        plugin: Option[Plugin],
        workflow: Option[Workflow],
        agentDefinition: Option[Definition],
        provider: Option[Provider],
        model: Option[Model]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Requested(createdBy: Option[By], via: Option[Via]) derives KindlingsJsonValueCodec, KindlingsSchema

    object Requested:
      def header: String = "X-Histmersion-Creation"

      def unstated: Requested = Requested(createdBy = None, via = None)

      extension (asked: Requested)
        def over(transported: Requested): Requested =
          Requested(createdBy = asked.createdBy.orElse(transported.createdBy), via = asked.via.orElse(transported.via))

        def written: String = writeToString(asked)

  enum Via derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("rest") case Rest
    @named("cli") case Cli
    @named("web") case Web

  extension (creation: Creation)
    def line(at: Option[String]): String =
      (Vector("Created", s"by ${creation.who}") ++ creation.surface.map(surface => s"via ${surface.wording}") ++
        at.map(moment => s"at $moment")).mkString(" ")

    def who: String = creation.kind match
      case Kind.Manual       => "a person"
      case Kind.Unattributed => "an unnamed caller"
      case Kind.Unknown      => "someone not recorded"
      case Kind.Automated    =>
        val agent = creation.agent.fold("an automated caller")(_.wording)
        val workflow = creation.workflow.fold("")(workflow => s" in workflow ${workflow.shown}")
        val plugin = creation.plugin.fold("")(plugin => s" of ${plugin.shown}")
        agent + workflow + plugin

  extension (surface: Surface)
    def wording: String = surface match
      case Surface.Web      => "the web page"
      case Surface.Cli      => "the command line"
      case Surface.Rest     => "the REST API"
      case Surface.Mcp      => "the MCP"
      case Surface.Internal => "the server itself"

  extension (agent: Agent)
    def wording: String = (agent.kind, agent.definition, agent.provider, agent.model) match
      case (Agent.Runner.Code, _, _, _)                       => "code"
      case (_, Some(definition), Some(provider), Some(model)) =>
        s"the agent ${definition.shown} (${provider.shown} ${model.shown})"
      case (_, Some(definition), _, _) => s"a model of the agent ${definition.shown}"
      case _                           => "a model"

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("manual") case Manual
    @named("automated") case Automated
    @named("unattributed") case Unattributed
    @named("unknown") case Unknown

  enum Surface derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("rest") case Rest
    @named("mcp") case Mcp
    @named("cli") case Cli
    @named("web") case Web
    @named("internal") case Internal

  final case class Agent(
      kind: Agent.Runner,
      definition: Option[Definition],
      provider: Option[Provider],
      model: Option[Model]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Agent:
    enum Runner derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("model") case Model
      @named("code") case Code

  type Plugin = Plugin.T
  object Plugin extends Newtype[String, Pure]

  type Workflow = Workflow.T
  object Workflow extends Newtype[String, Pure]

  type Definition = Definition.T
  object Definition extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Model = Model.T
  object Model extends Newtype[String, Pure]

  type Job = Job.T
  object Job extends Newtype[String, Pure]
