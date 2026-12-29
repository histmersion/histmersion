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
    digestHour: AutopilotInfo.Count,
    goals: Vector[AutopilotInfo.GoalProgress],
    ingests: AutopilotInfo.Ingests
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

  @encodedName("AutopilotIngests")
  final case class Ingests(today: Count, cap: Count, backlog: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  object Ingests:
    private[autopilot] def line(ingests: Ingests): String =
      s"legal open-access ingests today: ${ingests.today.shown}" +
        (if ingests.cap == Count(0) then "" else s" of ${ingests.cap.shown} (all watchers)") +
        s"; ${ingests.backlog.shown} waiting to be ingested"

  @encodedName("AutopilotManagerBrief")
  final case class ManagerBrief(id: Text, kind: Text, state: Text) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("AutopilotGoalProgress")
  final case class GoalProgress(
      slug: Text,
      title: Text,
      stage: Text,
      parent: Option[Text],
      managers: Vector[ManagerBrief],
      sources: Count,
      articles: Count,
      openApprovals: Count,
      lastActivity: Option[At],
      doneLastWeek: Count,
      open: Count,
      etaDays: Option[Count]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  private def goalLine(goal: GoalProgress): String =
    s"- ${goal.slug.shown} (${goal.stage.shown}): ${goal.sources.shown} source(s), ${goal.articles.shown} article(s), " +
      s"${goal.openApprovals.shown} open approval(s); pace ${goal.doneLastWeek.shown} done in 7 days, " +
      s"${goal.open.shown} open, ETA ${goal.etaDays.fold("unknown")(days => s"${days.shown} day(s)")}" +
      goal.lastActivity.fold("")(at => s"; last activity ${at.shown}") +
      (if goal.managers.isEmpty then ""
       else s"; managers ${goal.managers.map(found => s"${found.id.shown} ${found.state.shown}").mkString(", ")}")

  @encodedName("AutopilotMode")
  final case class Choice(mode: Mode, by: Option[Text]) derives KindlingsJsonValueCodec, KindlingsSchema

  def markdown(info: AutopilotInfo): Markdown =
    Markdown.lines(
      Vector(
        s"autopilot: ${info.mode.shown}" +
          info.changedBy.fold("")(by => s" (by ${by.shown}${info.changedAt.fold("")(at => s", ${at.shown}")})") +
          info.drainSince.fold("")(at => s"; draining since ${at.shown}") +
          info.drainedAt.fold("")(at => s"; drained at ${at.shown}"),
        s"goal plans: ${info.goalPlans.shown}; digest after ${info.digestHour.shown}:00 UTC",
        Ingests.line(info.ingests)
      ) ++ Option.when(info.paused.nonEmpty)(s"paused by it: ${info.paused.map(_.shown).mkString(", ")}").toVector ++
        info.decisions.map(found =>
          s"- ${found.kind.shown}: ${found.mode.shown}, ${found.decidedToday.shown} of ${found.capToday.shown} today " +
            s"(${found.perDay.shown} a day), ${found.open.shown} open"
        ) ++ info.cadences.map(found => s"- ${found.name.shown}: ${found.last.fold("never")(_.shown)}") ++
        Option.when(info.goals.nonEmpty)("goals:").toVector ++ info.goals.map(goalLine)
    )
