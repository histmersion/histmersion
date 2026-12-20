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

final case class DoctorInfo(
    reach: DoctorInfo.Reach,
    providers: Vector[DoctorInfo.Provider],
    checks: Vector[DoctorInfo.Check]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object DoctorInfo:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  enum Reach derives CanEqual:
    case Offline, Online

  type Offline = Offline.T
  object Offline extends Newtype[Boolean, Pure]:
    def reach(offline: Option[Offline]): Reach = if offline.exists(unwrap) then Reach.Offline else Reach.Online

  enum Level derives CanEqual:
    case Ok, Warn, Fail

  enum State derives CanEqual:
    case Registered, SwitchedOff

  enum Used derives CanEqual:
    case Used, Unused

  @encodedName("DoctorCheck")
  final case class Check(name: Name, level: Level, detail: Detail) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("DoctorProvider")
  final case class Provider(
      provider: Name,
      title: Detail,
      state: State,
      used: Used,
      models: Vector[ModelsInfo.Model],
      checks: Vector[Check],
      upstream: Vector[ModelsInfo.Model]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  private def line(check: Check): String =
    val mark = check.level match
      case Level.Ok   => "ok"
      case Level.Warn => "warn"
      case Level.Fail => "FAIL"
    s"- $mark ${check.name.shown}: ${check.detail.shown}"

  def markdown(doctor: DoctorInfo): Markdown =
    val reach = doctor.reach match
      case Reach.Offline => "offline: no provider was asked"
      case Reach.Online  => "online: each provider's free model listing was asked"
    Markdown.lines(
      Vector("# Agent doctor", "", reach, "") ++ doctor.checks.map(line) ++ doctor.providers.flatMap { provider =>
        val state = provider.state match
          case State.Registered  => if provider.used == Used.Used then "used" else "not used by any chain"
          case State.SwitchedOff => "switched off"
        Vector("", s"## ${provider.provider.shown} — ${provider.title.shown} ($state)") ++
          provider.models.map(model => s"- model `${model.shown}`") ++ provider.checks.map(line) ++
          Option.when(provider.upstream.nonEmpty)(s"- upstream lists ${provider.upstream.length} model(s)").toVector
      }
    )
