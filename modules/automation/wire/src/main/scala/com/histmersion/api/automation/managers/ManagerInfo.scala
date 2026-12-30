package com.histmersion
package api.automation.managers

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.goals.Goal as WireGoal
import api.kernel.Markdown
import api.kernel.creator.Creation
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

import scala.annotation.tailrec

@encodedName("ManagerInfo")
final case class ManagerInfo(
    id: ManagerInfo.Id,
    kind: ManagerInfo.Kind,
    goal: Option[WireGoal.Slug],
    state: ManagerInfo.State,
    pauseRuns: ManagerInfo.Flag,
    settings: Vector[ManagerInfo.Spec],
    effective: Vector[ManagerInfo.Spec],
    status: Option[ManagerInfo.Text],
    cron: Option[ManagerInfo.Cron],
    nextTick: Option[ManagerInfo.At],
    createdAt: ManagerInfo.At,
    updatedAt: ManagerInfo.At,
    creator: Creation,
    counts: ManagerInfo.Counts,
    lastEvent: Option[ManagerInfo.Event],
    spentTodayUsd: ManagerInfo.Spent,
    tokensToday: ManagerInfo.Tokens,
    backlog: Option[ManagerInfo.Backlog]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ManagerInfo:
  type Tokens = Tokens.T
  object Tokens extends Newtype[Long, Pure]:
    def none: Tokens = carry(0L)
    private[managers] def text(tokens: Tokens): String =
      @tailrec def scaled(value: BigDecimal, units: Vector[String], unit: String): String =
        units.headOption match
          case Some(next) if value >= 1000 => scaled(value / 1000, units.drop(1), next)
          case _                           =>
            if unit.isEmpty then value.toString else value.setScale(1, BigDecimal.RoundingMode.HALF_UP).toString + unit
      scaled(BigDecimal(unwrap(tokens)), Vector("k", "M", "G"), "")
    private[managers] def any(tokens: Tokens): Boolean = unwrap(tokens) > 0L

  @encodedName("ManagerBacklog")
  final case class Backlog(waiting: Count, days: Option[Count]) derives KindlingsJsonValueCodec, KindlingsSchema

  object Backlog:
    private[managers] def line(backlog: Backlog): String =
      val works = if Count.number(backlog.waiting) == 1 then "legal open-access work" else "legal open-access works"
      s"${backlog.waiting.shown} $works in the ingest backlog" + (backlog.days.map(Count.number) match
        case _ if Count.number(backlog.waiting) == 0 => ""
        case Some(0)                                 => " (drained today at the current allowance)"
        case Some(1)                                 => " (~1 more day at the current allowance)"
        case Some(days)                              => s" (~$days more days at the current allowance)"
        case None => " (not draining: auto-ingest off, a cap of 0, or the watcher not active)")

  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type State = State.T
  object State extends Newtype[String, Pure]
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]:
    private[managers] def on(flag: Flag): Boolean = unwrap(flag)
  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[managers] def of(text: String): Text = carry(text)
  type Cron = Cron.T
  object Cron extends Newtype[String, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[managers] def number(count: Count): Int = unwrap(count)
  type ItemId = ItemId.T
  object ItemId extends Newtype[Long, Pure]
  type ItemKind = ItemKind.T
  object ItemKind extends Newtype[String, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]
  type Priority = Priority.T
  object Priority extends Newtype[Int, Pure]
  type EventId = EventId.T
  object EventId extends Newtype[Long, Pure]
  type HintId = HintId.T
  object HintId extends Newtype[Long, Pure]
  type Action = Action.T
  object Action extends Newtype[String, Pure]
  type Usd = Usd.T
  object Usd extends Newtype[Double, Pure]
  type Spent = Spent.T
  object Spent extends Newtype[BigDecimal, Pure]:
    def none: Spent = carry(BigDecimal(0))
    private[managers] def text(spent: Spent): String =
      val amount = unwrap(spent)
      amount
        .setScale(
          if amount.signum != 0 && amount.abs < BigDecimal("0.1") then 4 else 2,
          BigDecimal.RoundingMode.HALF_UP
        )
        .toString
  type Sweep = Sweep.T
  object Sweep extends Newtype[String, Pure]

  @encodedName("ManagerTally")
  final case class Tally(status: Status, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ManagerKindTally")
  final case class KindTally(kind: ItemKind, work: Text, tallies: Vector[Tally], total: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerCounts")
  final case class Counts(byStatus: Vector[Tally], byKind: Vector[KindTally], total: Count, inFlight: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHold")
  final case class Hold(
      until: Option[Text],
      untilSource: Option[Text],
      reason: Text,
      hint: Option[HintId],
      untilApproval: Option[Approval.Id],
      focus: Option[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerItem")
  final case class Item(
      id: ItemId,
      manager: Id,
      kind: ItemKind,
      target: Target,
      status: Status,
      priority: Priority,
      attempts: Count,
      failures: Count,
      run: Option[RunInfo.Id],
      notBefore: Option[At],
      hold: Option[Hold],
      outcome: Option[Text],
      origin: Text,
      marks: Vector[Mark],
      createdAt: At,
      updatedAt: At
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerItemMark")
  final case class Mark(label: Text, text: Text) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ManagerEvent")
  final case class Event(id: EventId, item: Option[ItemId], run: Option[RunInfo.Id], at: At, kind: Text, text: Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHintEffect")
  final case class Effect(
      action: Action,
      targets: Vector[Target],
      tag: Option[Text],
      topic: Option[Text],
      goal: Option[WireGoal.Slug],
      until: Option[Text],
      untilSource: Option[Text],
      priority: Option[Priority],
      settings: Vector[Spec]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHint")
  final case class Hint(
      id: HintId,
      item: Option[ItemId],
      text: Text,
      effect: Option[Effect],
      author: Text,
      once: Flag,
      createdAt: At,
      retiredAt: Option[At],
      creator: Creation
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerList")
  final case class List(managers: Vector[ManagerInfo]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ManagerDetail")
  final case class Detail(manager: ManagerInfo, current: Vector[Item], hints: Vector[Hint], events: Vector[Event])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerItemPage")
  final case class ItemPage(items: Vector[Item], total: Count, offset: Count, limit: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerEventPage")
  final case class EventPage(events: Vector[Event], before: Option[EventId])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerCreate")
  final case class Create(
      kind: Kind,
      goal: Option[WireGoal.Slug],
      settings: Option[Vector[Spec]],
      active: Option[Flag],
      cron: Option[Cron],
      createdBy: Option[Creation.By],
      via: Option[Creation.Via]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerUpdate")
  final case class Update(settings: Option[Vector[Spec]], cron: Option[Cron])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerDeleted")
  final case class Deleted(id: Id) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ManagerAdd")
  final case class Add(kind: ItemKind, targets: Vector[Target], priority: Option[Priority])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerEnqueue")
  final case class Enqueue(
      kind: ItemKind,
      targets: Vector[Target],
      goal: Option[WireGoal.Slug],
      priority: Option[Priority]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerSkipped")
  final case class Skipped(target: Target, reason: Text) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ManagerAdded")
  final case class Added(manager: Id, items: Vector[Item], skipped: Vector[Skipped])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerItemPatch")
  final case class Patch(
      action: Action,
      priority: Option[Priority],
      until: Option[Text],
      untilSource: Option[Text],
      reason: Option[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHintAdd")
  final case class HintAdd(
      text: Text,
      item: Option[ItemId],
      once: Option[Flag],
      effect: Option[Effect],
      author: Option[Text],
      propose: Option[Flag],
      suggest: Option[Flag],
      createdBy: Option[Creation.By],
      via: Option[Creation.Via]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHintAdded")
  final case class HintAdded(hint: Hint, outcome: Text, approval: Option[Approval.Id], run: Option[RunInfo.Id])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ManagerHintRetired")
  final case class HintRetired(hint: Hint) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("GoalSchedule")
  final case class Schedule(
      goal: WireGoal.Slug,
      sweep: Sweep,
      cron: Option[Cron],
      enabled: Flag,
      budgetUsd: Option[Usd],
      next: Option[At],
      lastRun: Option[RunInfo.Id],
      lastRunAt: Option[At],
      note: Text,
      source: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("GoalSchedules")
  final case class Schedules(schedules: Vector[Schedule]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("GoalScheduleSet")
  final case class ScheduleSet(cron: Cron, enabled: Option[Flag], budgetUsd: Option[Usd])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("GoalScheduleRemoved")
  final case class ScheduleRemoved(goal: WireGoal.Slug, sweep: Sweep, removed: Flag)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("GoalArea")
  final case class Area(
      slug: WireGoal.Slug,
      goal: WireGoal.Put,
      plan: Option[Flag],
      seed: Option[Flag],
      watch: Option[Vector[Spec]],
      createdBy: Option[Creation.By],
      via: Option[Creation.Via]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("GoalAreaCreated")
  final case class AreaCreated(
      goal: WireGoal,
      run: Option[RunInfo.Id],
      seed: Option[ManagerInfo],
      watch: Option[ManagerInfo]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  extension (manager: ManagerInfo)
    private def line: String =
      val goal = manager.goal.fold("")(slug => s" for ${slug.shown}")
      val cron = manager.cron.fold("")(found => s", cron `${found.shown}`")
      val next = manager.nextTick.fold("")(at => s", next ${at.shown}")
      val status = manager.status.fold("")(found => s" — ${found.shown}")
      val counts = manager.counts.byStatus
        .filter(tally => Count.number(tally.count) > 0)
        .map(tally => s"${tally.status.shown} ${tally.count.shown}")
        .mkString(", ")
      s"- `${manager.id.shown}` (${manager.kind.shown}$goal): ${manager.state.shown}$cron$next" +
        (if counts.isEmpty then "" else s"; $counts") +
        s"; ${manager.counts.inFlight.shown} run(s) in flight; ${manager.today.shown}" +
        manager.backlogLine.fold("")(found => s"; ${found.shown}") +
        status

    def today: Text =
      val cap = manager.effective
        .map(_.shown)
        .collectFirst { case spec if spec.startsWith("dailyUsd=") => spec.stripPrefix("dailyUsd=") }
        .filter(found => found.toDoubleOption.exists(_ > 0))
      Text.of(
        s"today ${Spent.text(manager.spentTodayUsd)}${cap.fold("")(found => s" of $found")} USD" +
          (if Tokens.any(manager.tokensToday) then s", ${Tokens.text(manager.tokensToday)} tokens" else "")
      )

    def backlogLine: Option[Text] =
      manager.backlog.filter(found => Count.number(found.waiting) > 0).map(found => Text.of(Backlog.line(found)))

    def markdown: Markdown = Markdown.lines(Vector(manager.line) ++ detail(manager))

  private def detail(manager: ManagerInfo): Vector[String] =
    val settings =
      if manager.effective.isEmpty then Vector.empty
      else Vector(s"  settings: ${manager.effective.map(_.shown).mkString(", ")}")
    val kinds = manager.counts.byKind.map(kind =>
      val tallies = kind.tallies
        .filter(tally => Count.number(tally.count) > 0)
        .map(tally => s"${tally.status.shown} ${tally.count.shown}")
        .mkString(", ")
      s"  ${kind.kind.shown} (${kind.work.shown}): ${kind.total.shown}" + (if tallies.isEmpty then ""
                                                                           else s" — $tallies")
    )
    settings ++ kinds ++ manager.lastEvent.map(event => s"  last: ${eventLine(event)}").toVector

  private def itemLine(item: Item): String =
    val run = item.run.fold("")(id => s", run ${id.shown}")
    val hold = item.hold.fold("")(found => s", held: ${found.reason.shown}")
    val outcome = item.outcome.fold("")(found => s" — ${found.shown}")
    val marks = item.marks.map(mark => s"; ${mark.label.shown}: ${mark.text.shown}").mkString
    s"- #${item.id.shown} ${item.kind.shown} `${item.target.shown}`: ${item.status.shown}, priority " +
      s"${item.priority.shown}$run$hold$outcome$marks"

  private def eventLine(event: Event): String =
    s"${event.at.shown} ${event.kind.shown}: ${event.text.shown}"

  private def hintLine(hint: Hint): String =
    val once = if Flag.on(hint.once) then " (once)" else ""
    val retired = hint.retiredAt.fold("")(at => s", retired ${at.shown}")
    val effect = hint.effect.fold("")(found => s" → ${found.action.shown}")
    s"- hint #${hint.id.shown}$once: ${hint.text.shown}$effect$retired"

  private def scheduleLine(schedule: Schedule): String =
    val cron = schedule.cron.fold("no cron")(found => s"`${found.shown}`")
    val on = if Flag.on(schedule.enabled) then "on" else "off"
    val next = schedule.next.fold("")(at => s", next ${at.shown}")
    s"- ${schedule.goal.shown} ${schedule.sweep.shown}: $cron, $on$next — ${schedule.note.shown}"

  object List:
    def markdown(list: List): Markdown =
      if list.managers.isEmpty then Markdown.lines(Vector("no managers"))
      else Markdown.lines(list.managers.map(_.line))

  object Detail:
    def markdown(detail: Detail): Markdown =
      Markdown.lines(
        Vector(detail.manager.line) ++ ManagerInfo.detail(detail.manager) ++
          Option.when(detail.current.nonEmpty)("").toVector ++ detail.current.map(itemLine) ++
          Option.when(detail.hints.nonEmpty)("").toVector ++ detail.hints.map(hintLine) ++
          Option.when(detail.events.nonEmpty)("").toVector ++ detail.events.map(event => s"- ${eventLine(event)}")
      )

  object ItemPage:
    def markdown(page: ItemPage): Markdown =
      Markdown.lines(
        Vector(s"${page.total.shown} items (from ${page.offset.shown}, at most ${page.limit.shown})") ++
          page.items.map(itemLine)
      )

  object EventPage:
    def markdown(page: EventPage): Markdown =
      Markdown.lines(
        (if page.events.isEmpty then Vector("no events") else page.events.map(event => s"- ${eventLine(event)}")) ++
          page.before.map(id => s"older: before ${id.shown}").toVector
      )

  object Deleted:
    def markdown(deleted: Deleted): Markdown = Markdown.lines(Vector(s"deleted manager `${deleted.id.shown}`"))

  object Added:
    def markdown(added: Added): Markdown =
      Markdown.lines(
        Vector(s"manager `${added.manager.shown}`: ${added.items.size} enqueued") ++ added.items.map(itemLine) ++
          added.skipped.map(skipped => s"- skipped `${skipped.target.shown}`: ${skipped.reason.shown}")
      )

  object Item:
    def markdown(item: Item): Markdown = Markdown.lines(Vector(itemLine(item)))

  object HintAdded:
    def markdown(added: HintAdded): Markdown =
      Markdown.lines(
        Vector(hintLine(added.hint), s"  ${added.outcome.shown}") ++
          added.approval.map(id => s"  approval ${id.shown} waits for a person").toVector ++
          added.run.map(id => s"  run ${id.shown} reads it").toVector
      )

  object HintRetired:
    def markdown(retired: HintRetired): Markdown = Markdown.lines(Vector(hintLine(retired.hint)))

  @encodedName("ManagerHints")
  final case class Hints(hints: Vector[Hint]) derives KindlingsJsonValueCodec, KindlingsSchema

  object Hints:
    def markdown(listed: Hints): Markdown =
      val hints = listed.hints
      if hints.isEmpty then Markdown.lines(Vector("no hints")) else Markdown.lines(hints.map(hintLine))

  object Schedules:
    def markdown(schedules: Schedules): Markdown =
      if schedules.schedules.isEmpty then Markdown.lines(Vector("no schedules"))
      else Markdown.lines(schedules.schedules.map(scheduleLine))

  object Schedule:
    def markdown(schedule: Schedule): Markdown = Markdown.lines(Vector(scheduleLine(schedule)))

  object ScheduleRemoved:
    def markdown(removed: ScheduleRemoved): Markdown =
      Markdown.lines(
        Vector(
          if Flag.on(removed.removed) then s"removed the ${removed.sweep.shown} schedule of ${removed.goal.shown}"
          else s"${removed.goal.shown} had no ${removed.sweep.shown} schedule"
        )
      )

  object AreaCreated:
    def markdown(created: AreaCreated): Markdown =
      Markdown.lines(
        Vector(s"created the research area ${created.goal.slug.shown}") ++
          created.run.map(id => s"- plan run ${id.shown}").toVector ++
          created.seed.map(_.line).toVector ++ created.watch.map(_.line).toVector
      )
