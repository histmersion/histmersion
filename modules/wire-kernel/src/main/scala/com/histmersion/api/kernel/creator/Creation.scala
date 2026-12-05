package com.histmersion.api.kernel.creator

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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
