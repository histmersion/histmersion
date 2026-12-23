package com.histmersion
package api.automation.autopilot

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("AutopilotStatus")
final case class AutopilotInfo(
    mode: AutopilotInfo.Mode,
    changedBy: Option[AutopilotInfo.Text],
    changedAt: Option[AutopilotInfo.At],
    drainSince: Option[AutopilotInfo.At],
    drainedAt: Option[AutopilotInfo.At],
    paused: Vector[AutopilotInfo.Text],
    cadences: Vector[AutopilotInfo.Cadence],
    decisions: Vector[AutopilotInfo.Decisions],
    goalPlans: AutopilotInfo.Text,
    digestHour: AutopilotInfo.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object AutopilotInfo:
  type Mode = Mode.T
  object Mode extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type At = At.T
  object At extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  @encodedName("AutopilotCadence")
  final case class Cadence(name: Text, last: Option[At]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("AutopilotDecisions")
  final case class Decisions(
      kind: Text,
      mode: Mode,
      perDay: Count,
      capToday: Count,
      open: Count,
      decidedToday: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AutopilotMode")
  final case class Choice(mode: Mode, by: Option[Text]) derives KindlingsJsonValueCodec, KindlingsSchema

  def markdown(info: AutopilotInfo): Markdown =
    Markdown.lines(
      Vector(
        s"autopilot: ${info.mode.shown}" +
          info.changedBy.fold("")(by => s" (by ${by.shown}${info.changedAt.fold("")(at => s", ${at.shown}")})") +
          info.drainSince.fold("")(at => s"; draining since ${at.shown}") +
          info.drainedAt.fold("")(at => s"; drained at ${at.shown}"),
        s"goal plans: ${info.goalPlans.shown}; digest after ${info.digestHour.shown}:00 UTC"
      ) ++ Option.when(info.paused.nonEmpty)(s"paused by it: ${info.paused.map(_.shown).mkString(", ")}").toVector ++
        info.decisions.map(found =>
          s"- ${found.kind.shown}: ${found.mode.shown}, ${found.decidedToday.shown} of ${found.capToday.shown} today " +
            s"(${found.perDay.shown} a day), ${found.open.shown} open"
        ) ++ info.cadences.map(found => s"- ${found.name.shown}: ${found.last.fold("never")(_.shown)}")
    )
