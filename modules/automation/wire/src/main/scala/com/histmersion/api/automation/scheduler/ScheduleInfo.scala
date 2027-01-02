package com.histmersion
package api.automation.scheduler

import api.automation.goals.Goal as WireGoal
import api.kernel.Markdown
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema.annotations.encodedName

@encodedName("Schedule")
final case class ScheduleInfo(
    at: SchedulerInfo.At,
    mode: SchedulerInfo.Text,
    lastPass: Option[SchedulerInfo.At],
    lastPassSeconds: Option[SchedulerInfo.Seconds],
    goals: Vector[ScheduleInfo.Row]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ScheduleInfo:
  @encodedName("ScheduleFiring")
  final case class Firing(
      manager: SchedulerInfo.Manager,
      cron: SchedulerInfo.Text,
      state: SchedulerInfo.Code,
      next: Option[SchedulerInfo.At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ScheduleWait")
  final case class Wait(
      item: SchedulerInfo.ItemId,
      manager: SchedulerInfo.Manager,
      target: SchedulerInfo.Target,
      code: SchedulerInfo.Code,
      why: SchedulerInfo.Text,
      position: SchedulerInfo.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ScheduleHold")
  final case class Hold(code: SchedulerInfo.Code, why: SchedulerInfo.Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ScheduleRow")
  final case class Row(
      goal: Option[WireGoal.Slug],
      next: Option[SchedulerInfo.At],
      due: SchedulerInfo.Flag,
      firings: Vector[Firing],
      started: SchedulerInfo.Count,
      waiting: Vector[Wait],
      holds: Vector[Hold],
      notDueUntil: Option[SchedulerInfo.At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  def markdown(schedule: ScheduleInfo): Markdown =
    Markdown.lines(
      Vector(
        s"### What runs next (${schedule.at.shown}, UTC)",
        SchedulerInfo.passLine(schedule.mode, schedule.lastPass, schedule.lastPassSeconds).shown
      ) ++ (if schedule.goals.isEmpty then Vector("nothing is scheduled and nothing waits")
            else schedule.goals.flatMap(row))
    )

  private def row(found: Row): Vector[String] =
    val name = found.goal.fold("without a goal")(goal => s"goal ${goal.shown}")
    val when =
      if found.due == SchedulerInfo.Flag(literal = true) then "a cron is due now"
      else found.next.fold("no cron firing ahead")(at => s"next firing ${at.shown}")
    val holds = if found.holds.isEmpty then "" else s"; held by ${found.holds.map(_.code.shown).mkString(", ")}"
    Vector(
      s"- **$name**: $when; ${found.started.shown} started on the last pass, ${found.waiting.size} waiting$holds" +
        found.notDueUntil.fold("")(at => s"; more work is due at ${at.shown}")
    ) ++ found.firings.map(firing =>
      s"  - cron `${firing.cron.shown}` of ${firing.manager.shown}: ${firing.state.shown}" +
        firing.next.fold("")(at => s" ${at.shown}")
    ) ++ found.waiting.map(waiting =>
      s"  - #${waiting.item.shown} `${waiting.target.shown}` [#${waiting.position.shown}]: " +
        s"${waiting.code.shown}: ${waiting.why.shown}"
    )
