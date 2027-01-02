package com.histmersion
package api.automation.scheduler

import api.automation.goals.Goal as WireGoal
import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

@encodedName("SchedulerStatus")
final case class SchedulerInfo(
    strategy: SchedulerInfo.Strategy,
    from: SchedulerInfo.Text,
    changedBy: Option[SchedulerInfo.Text],
    mode: SchedulerInfo.Text,
    maxRuns: SchedulerInfo.Count,
    occupied: SchedulerInfo.Count,
    types: Vector[SchedulerInfo.Job],
    started: Vector[SchedulerInfo.Line],
    waiting: Vector[SchedulerInfo.Line],
    waitingTotal: SchedulerInfo.Count,
    draining: SchedulerInfo.Flag,
    settings: Vector[SchedulerInfo.Text],
    changes: Vector[SchedulerInfo.Text],
    strategies: Vector[SchedulerInfo.Offered],
    pools: Vector[SchedulerInfo.PoolUse],
    forPerson: SchedulerInfo.Count,
    lastPass: Option[SchedulerInfo.At],
    lastPassSeconds: Option[SchedulerInfo.Seconds]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object SchedulerInfo:
  @encodedName("SchedulerStrategy")
  final case class Offered(name: Strategy, describe: Text) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("SchedulerPoolUse")
  final case class PoolUse(pool: Text, used: Count, cap: Option[Count]) derives KindlingsJsonValueCodec, KindlingsSchema

  type Strategy = Strategy.T
  object Strategy extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[scheduler] def said(text: String): Text = carry(text)
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[scheduler] def tallied[A](values: Vector[A]): Count = carry(values.size)
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]:
    private[scheduler] def on(flag: Flag): Boolean = unwrap(flag)
  type ItemId = ItemId.T
  object ItemId extends Newtype[Long, Pure]
  type ApprovalId = ApprovalId.T
  object ApprovalId extends Newtype[Long, Pure]
  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Pure]
  type Manager = Manager.T
  object Manager extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
  type Code = Code.T
  object Code extends Newtype[String, Pure]
  type Ref = Ref.T
  object Ref extends Newtype[String, Pure]
  type Days = Days.T
  object Days extends Newtype[Int, Pure]
  type Level = Level.T
  object Level extends Newtype[Int, Pure]
  type Action = Action.T
  object Action extends Newtype[String, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]

  def passLine(mode: Text, lastPass: Option[At], lastPassSeconds: Option[Seconds]): Text =
    (lastPass, lastPassSeconds) match
      case (Some(at), Some(seconds)) if mode == Text("live") =>
        Text.said(s"last pass ${seconds.shown} s ago (live, at ${at.shown})")
      case (Some(at), Some(seconds)) =>
        Text.said(
          s"last real pass ${seconds.shown} s ago (at ${at.shown}); this answer is a dry pass: nothing was started"
        )
      case _ => Text("no pass since the restart: dry pass, nothing was started")

  @encodedName("SchedulerJob")
  final case class Job(job: Kind, label: Text, weight: Level, priority: Level, recent: Count, waiting: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SchedulerLine")
  final case class Line(
      item: ItemId,
      manager: Manager,
      kind: Kind,
      job: Kind,
      target: Target,
      goal: Option[WireGoal.Slug],
      priority: Level,
      waitedMinutes: Minutes,
      code: Code,
      why: Text,
      position: Option[Count]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SchedulerSet")
  final case class Choice(strategy: Strategy, by: Option[Text]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("SchedulerWhy")
  final case class Why(
      item: ItemId,
      manager: Manager,
      kind: Kind,
      target: Target,
      status: Text,
      code: Code,
      why: Text,
      position: Option[Count],
      approval: Option[ApprovalId]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SchedulerStall")
  final case class Stall(goal: WireGoal.Slug, idleDays: Days, code: Code, why: Text, unblock: Action)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SchedulerStalls")
  final case class Stalls(days: Days, at: Text, stalls: Vector[Stall], byReason: Vector[ReasonCount])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("StallReasonCount")
  final case class ReasonCount(code: Code, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("FocusLine")
  final case class Focused(goal: WireGoal.Slug, stage: Code, why: Text, pinned: Flag, priority: Level)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FocusStatus")
  final case class Focus(
      max: Option[Count],
      from: Text,
      active: Vector[Focused],
      queued: Vector[Focused],
      queuedTotal: Count,
      inForce: Flag
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FocusSet")
  final case class FocusSet(action: Action, goal: Option[WireGoal.Slug], value: Option[Level])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  def markdown(info: SchedulerInfo): Markdown =
    Markdown.lines(
      info.changes.map(_.shown) ++
        Vector(
          passLine(info.mode, info.lastPass, info.lastPassSeconds).shown,
          s"strategy ${info.strategy.shown} (from ${info.from.shown}${info.changedBy.fold("")(by => s", by ${by.shown}")}); " +
            s"${info.mode.shown} pass; places ${info.occupied.shown}/${info.maxRuns.shown}" +
            (if Flag.on(info.draining) then "; draining: nothing new starts" else "")
        ) ++ info.types.map(job =>
          s"- ${job.job.shown}: weight ${job.weight.shown}, priority ${job.priority.shown}, " +
            s"${job.recent.shown} recent, ${job.waiting.shown} waiting"
        ) ++ Option.when(info.started.nonEmpty)("started:").toVector ++ info.started.map(line) ++
        Option.when(info.waiting.nonEmpty)(s"waiting (${info.waitingTotal.shown}):").toVector ++
        info.waiting.map(line) ++ info.settings.map(setting => s"- ${setting.shown}") ++
        Option
          .when(info.pools.nonEmpty)(
            "plan pools: " + info.pools
              .map(use => s"${use.pool.shown} ${use.used.shown}${use.cap.fold("")(cap => s" of ${cap.shown}")}")
              .mkString(", ")
          )
          .toVector ++
        Option
          .when(info.forPerson != Count(0))(
            s"${info.forPerson.shown} waiting for a person's approval of a plan or filter: they hold no place"
          )
          .toVector ++
        Option.when(info.strategies.nonEmpty)("strategies:").toVector ++
        info.strategies.map(offered =>
          s"- `${offered.name.shown}`${if offered.name == info.strategy then " (in effect)" else ""}: " +
            offered.describe.shown
        )
    )

  private def line(found: Line): String =
    s"- #${found.item.shown} ${found.manager.shown} ${found.kind.shown} `${found.target.shown}`" +
      found.goal.fold("")(goal => s" (goal ${goal.shown})") +
      s": ${found.code.shown}: ${found.why.shown}" + found.position.fold("")(at => s" [#${at.shown}]")

  object Why:
    def markdown(why: Why): Markdown =
      Markdown.lines(
        Vector(
          s"#${why.item.shown} ${why.manager.shown} ${why.kind.shown} `${why.target.shown}` (${why.status.shown}): " +
            s"${why.code.shown}: ${why.why.shown}"
        )
      )

  object Stalls:
    def counted(stalls: Vector[Stall]): Vector[ReasonCount] =
      stalls
        .map(_.code)
        .distinct
        .map(code => ReasonCount(code, Count.tallied(stalls.filter(_.code == code))))
        .sortWith((a, b) =>
          Ordering[Count].gt(a.count, b.count) || (a.count == b.count && Ordering[Code].lt(a.code, b.code))
        )

    def markdown(stalls: Stalls): Markdown =
      if stalls.stalls.isEmpty then Markdown.lines(Vector(s"no goal stalled for ${stalls.days.shown} days"))
      else
        Markdown.lines(
          Vector(
            s"${stalls.stalls.size} stalled: " +
              stalls.byReason.map(found => s"${found.code.shown} ${found.count.shown}").mkString(" · ")
          ) ++
            stalls.stalls.map(stall =>
              s"- ${stall.goal.shown}: idle ${stall.idleDays.shown} days: ${stall.code.shown}: ${stall.why.shown} " +
                s"(unblock: ${stall.unblock.shown})"
            )
        )

  object Focus:
    def markdown(focus: Focus): Markdown =
      Markdown.lines(
        Vector(
          s"focus: max ${focus.max.fold("none")(_.shown)} (from ${focus.from.shown})" +
            (if Flag.on(focus.inForce) then ""
             else "; not in force: the pins and priorities rank the scheduler's goals")
        ) ++ focus.active.map(focused) ++
          Option.when(focus.queued.nonEmpty)(s"waiting (${focus.queuedTotal.shown}):").toVector ++
          focus.queued.map(focused)
      )

    private def focused(found: Focused): String =
      s"- ${found.goal.shown} (${found.stage.shown}): ${found.why.shown}" +
        (if Flag.on(found.pinned) then ", pinned" else "") + s", priority ${found.priority.shown}"
