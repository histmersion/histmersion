package com.histmersion
package api.automation.models

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("AiProviders")
final case class ProvidersInfo(
    noneUsable: ProvidersInfo.NoneUsable,
    providers: Vector[ProvidersInfo.Provider],
    roles: Vector[ProvidersInfo.Role],
    changes: Vector[ProvidersInfo.Text]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ProvidersInfo:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type On = On.T
  object On extends Newtype[Boolean, Pure]

  type NoneUsable = NoneUsable.T
  object NoneUsable extends Newtype[Boolean, Pure]

  @encodedName("AiProviderState")
  enum State derives CanEqual:
    case On, Off

  @encodedName("AiRoleRuns")
  enum Standing derives CanEqual:
    case Runs, Waits, Unusable

  @encodedName("AiNotReadyReason")
  enum Reason derives CanEqual:
    case Off, NotSignedIn, NotReady, Exhausted, PlanOnly

  @encodedName("AiProvider")
  final case class Provider(provider: Name, plugin: Name, title: Text, state: State)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AiNotReady")
  final case class NotReady(model: ModelsInfo.Model, reason: Reason, detail: Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AiRoleStanding")
  final case class Role(
      role: ModelsInfo.Role,
      standing: Standing,
      model: Option[ModelsInfo.Model],
      notReady: Vector[NotReady]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AiProviderSwitch")
  final case class Switch(on: On) derives KindlingsJsonValueCodec, KindlingsSchema

  def noneLine: Text = Text("AI: none usable: no AI provider can run any agent role (switch one on)")

  def markdown(info: ProvidersInfo): Markdown =
    Markdown.lines(
      info.changes.map(_.shown) ++
        Vector(
          "# AI providers",
          "",
          if info.noneUsable == NoneUsable(literal = true) then noneLine.shown
          else "at least one agent role has a model that can run",
          ""
        ) ++ info.providers.map(provider =>
          val state = provider.state match
            case State.On  => "on"
            case State.Off => "off"
          s"- ${provider.provider.shown} (${provider.title.shown}, plugin ${provider.plugin.shown}): $state"
        ) ++ Vector("", "## Roles") ++ info.roles.flatMap { role =>
          val head = role.standing match
            case Standing.Runs     => s"runs ${role.model.fold("")(model => s"`${model.shown}`")}"
            case Standing.Waits    => "waits: every model's allowance is spent for now"
            case Standing.Unusable => "no usable model"
          Vector(s"- ${role.role.shown}: $head") ++ role.notReady.map(found =>
            s"  - `${found.model.shown}` not ready: ${found.detail.shown}"
          )
        }
    )
