package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.entity.Id as EntityId
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

object Schedules:
  enum Sweep(val wire: Manager.Config.Sweep, val item: ManagerKindDefinition.Item) derives CanEqual:
    case Acquisition extends Sweep(Manager.Config.Sweep("acquisition"), ManagerKindDefinition.Item("acquisition-sweep"))
    case Currency extends Sweep(Manager.Config.Sweep("currency"), ManagerKindDefinition.Item("currency-check"))

  object Sweep:
    def read(wire: Manager.Config.Sweep): Option[Sweep] = values.find(_.wire == wire)
    def of(config: Manager.Config): Vector[Sweep] =
      config.sweeps.fold(values.toVector)(found => values.toVector.filter(sweep => found.contains(sweep.wire)))

  def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("watch")

  def watcher(goal: Goal.Slug): Manager.Id = Words.watcher(goal)

  final case class Legacy(
      goal: Goal.Slug,
      sweep: Sweep,
      cron: Cron.Text,
      enabled: Manager.Config.Flag,
      budget: Option[Manager.Config.Usd],
      next: Option[Cron.Time]
  ) derives CanEqual

  final case class Existing(config: Manager.Config, cron: Option[Cron.Text], next: Option[Cron.Time]) derives CanEqual

  final case class Plan(config: Manager.Config, cron: Option[Cron.Text], next: Option[Cron.Time], notes: Vector[Note])
      derives CanEqual

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  enum Source derives CanEqual:
    case Watcher, Legacy

  final case class View(
      goal: Goal.Slug,
      sweep: Sweep,
      cron: Option[Cron.Text],
      enabled: Manager.Config.Flag,
      budget: Option[Manager.Config.Usd],
      next: Option[Cron.Time],
      lastRun: Option[EntityId[RunJobs.Row]],
      lastRunAt: Option[Manager.Time],
      note: Note,
      source: Source
  ) derives CanEqual

  def migrate(existing: Option[Existing], schedules: Vector[Legacy], now: Cron.Time): Plan =
    val ordered = schedules.sortBy(_.sweep.ordinal)
    val on = ordered.filter(found => Words.on(found.enabled))
    val off = ordered.filterNot(found => Words.on(found.enabled))
    val base = existing.fold(Manager.Config.empty.modify(_.sweeps).setTo(Some(Vector.empty)))(_.config)
    val had = existing.fold(Vector.empty[Sweep])(found => Sweep.of(found.config))
    val sweeps = Sweep.values.toVector.filter(sweep => had.contains(sweep) || on.exists(_.sweep == sweep))
    def gap(found: Legacy): Duration =
      Cron.parse(found.cron).toOption.flatMap(_.shortestGap(now)).getOrElse(Duration.ofSeconds(Long.MaxValue))
    val pick = (if on.nonEmpty then on else ordered).sortBy(found => (gap(found), found.sweep.ordinal)).headOption
    val own = existing.flatMap(_.cron)
    val cron = own.orElse(pick.map(_.cron))
    val next =
      if own.isDefined then existing.flatMap(_.next)
      else pick.filter(found => Words.on(found.enabled)).flatMap(_.next)
    val budget = base.budgetUsd
      .orElse(ordered.find(_.sweep == Sweep.Acquisition).flatMap(_.budget))
      .orElse(ordered.flatMap(_.budget).headOption)
    val notes =
      on.map(found => Words.swept(found)) ++ off.map(found => Words.off(found)) ++
        (own match
          case Some(kept) => ordered.filterNot(_.cron == kept).map(found => Words.kept(kept, found))
          case None       =>
            pick.toVector.flatMap(chosen =>
              on.filter(found => found.sweep != chosen.sweep && found.cron != chosen.cron)
                .map(found => Words.shared(chosen = chosen, found = found))
            ))
    Plan(base.modify(_.sweeps).setTo(Some(sweeps.map(_.wire))).modify(_.budgetUsd).setTo(budget), cron, next, notes)

  def view(manager: Manager, items: Vector[Manager.Item]): Vector[View] =
    manager.goal.toVector.flatMap { goal =>
      Sweep.of(manager.config).map { sweep =>
        val item = items.filter(_.kind == sweep.item).sortBy(_.id).lastOption
        View(
          goal = goal,
          sweep = sweep,
          cron = manager.cron,
          enabled = Words.flag(manager.cron.isDefined),
          budget = manager.config.budgetUsd,
          next = manager.nextTick,
          lastRun = item.flatMap(_.run),
          lastRunAt = item.filter(_.run.isDefined).map(_.updated),
          note = Words.state(manager, item),
          source = Source.Watcher
        )
      }
    }

  def legacy(found: Legacy): View = View(
    goal = found.goal,
    sweep = found.sweep,
    cron = Some(found.cron),
    enabled = found.enabled,
    budget = found.budget,
    next = found.next,
    lastRun = None,
    lastRunAt = None,
    note = Note("not moved into its watcher yet: the next manager tick moves it"),
    source = Source.Legacy
  )

  private object Words extends Newtype[String, Pure]:
    private[Schedules] def watcher(goal: Goal.Slug): Manager.Id =
      Manager.Id.lift.carried(carry(s"watch:${unwrap(lift.carried(goal)).trim}"))
    private[Schedules] def on(flag: Manager.Config.Flag): Boolean = Flags.on(flag)
    private[Schedules] def flag(on: Boolean): Manager.Config.Flag = Flags.of(on)
    private[Schedules] def swept(found: Legacy): Note =
      note(s"${text(found.sweep.wire)} schedule `${text(found.cron)}` → the ${text(found.sweep.item)} sweep")
    private[Schedules] def off(found: Legacy): Note =
      note(s"${text(found.sweep.wire)} schedule `${text(found.cron)}` was off: not swept")
    private[Schedules] def kept(own: Cron.Text, found: Legacy): Note =
      note(s"its cron `${text(own)}` kept over the ${text(found.sweep.wire)} schedule's `${text(found.cron)}`")
    private[Schedules] def shared(chosen: Legacy, found: Legacy): Note =
      note(
        s"one cron for both: `${text(chosen.cron)}` (fires most often) over the ${text(found.sweep.wire)} " +
          s"schedule's `${text(found.cron)}`"
      )
    private[Schedules] def state(manager: Manager, item: Option[Manager.Item]): Note =
      val id = text(manager.id)
      note(manager.state match
        case Manager.State.Active  => s"watcher $id" + item.flatMap(_.outcome).fold("")(found => s": ${text(found)}")
        case Manager.State.Paused  => s"watcher $id is paused: resume it for this schedule to fire"
        case Manager.State.Stopped => s"watcher $id is stopped")
    private def note(raw: String): Note = Note.lift.carried(carry(raw.take(500)))
    private def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

  private object Flags extends Newtype[Boolean, Pure]:
    private[Schedules] def on(flag: Manager.Config.Flag): Boolean = unwrap(lift.carried(flag))
    private[Schedules] def of(on: Boolean): Manager.Config.Flag = Manager.Config.Flag.lift.carried(carry(on))
