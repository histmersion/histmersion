package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}

trait ScheduleService:
  def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.View]]
  def set(asked: ScheduleService.Asked)(using Creator): Either[Problems, Schedules.View]
  def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, ScheduleService.Removal]
  def converted(using Creator): Either[Problems, Vector[ScheduleService.Converted]]

object ScheduleService:
  final case class Asked(
      goal: Goal.Slug,
      sweep: Schedules.Sweep,
      cron: Cron.Text,
      enabled: Manager.Config.Flag,
      budget: Option[Manager.Config.Usd],
      least: Duration
  ) derives CanEqual

  enum Removal derives CanEqual:
    case Removed, Kept

  final case class Converted(goal: Goal.Slug, watcher: Manager.Id, created: Watcher, schedules: Count) derives CanEqual

  enum Watcher derives CanEqual:
    case New, Existing

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[managers] def of(count: Int): Count = carry(count)

  trait Repository:
    def goals(using ReadTx): Either[Problems, Vector[Goal.Slug]]
    def listed(goal: Option[Goal.Slug])(using ReadTx): Either[Problems, Vector[Schedules.Legacy]]
    def taken(goal: Goal.Slug)(using WriteTx): Either[Problems, Vector[Schedules.Legacy]]
    def removed(goal: Goal.Slug, sweep: Schedules.Sweep)(using WriteTx): Either[Problems, Removal]

  private trait Legacy:
    def goals: Either[Problems, Vector[Goal.Slug]]
    def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.Legacy]]
    def taken(goal: Goal.Slug): Either[Problems, Vector[Schedules.Legacy]]
    def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, Removal]

  def apply(
      transactor: Transactor,
      shared: SharedTransactor,
      repository: Repository,
      managers: ManagerService,
      clock: Clock
  ): ScheduleService =
    Implementation(
      new Legacy:
        def goals: Either[Problems, Vector[Goal.Slug]] = transactor.read(repository.goals)
        def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.Legacy]] =
          transactor.read(repository.listed(goal))
        def taken(goal: Goal.Slug): Either[Problems, Vector[Schedules.Legacy]] =
          transactor.write(repository.taken(goal))
        def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, Removal] =
          transactor.write(repository.removed(goal, sweep))
      ,
      shared,
      managers,
      clock
    )

  final class InMemory(
      state: SharedState[Vector[Schedules.Legacy]],
      shared: SharedTransactor,
      managers: ManagerService,
      clock: Clock
  ) extends ScheduleService:
    private val delegate = Implementation(
      new Legacy:
        def goals: Either[Problems, Vector[Goal.Slug]] = Right(state.get().map(_.goal).distinct.sorted)
        def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.Legacy]] =
          Right(ordered(state.get().filter(found => goal.forall(_ == found.goal))))
        def taken(goal: Goal.Slug): Either[Problems, Vector[Schedules.Legacy]] = state.atomically {
          val gone = ordered(state.get().filter(_.goal == goal))
          val _ = state.updateAndGet(_.filterNot(_.goal == goal))
          Right(gone)
        }
        def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, Removal] = state.atomically {
          val before = state.get()
          val after = before.filterNot(found => found.goal == goal && found.sweep == sweep)
          state.set(after)
          Right(if after.size == before.size then Removal.Kept else Removal.Removed)
        }
      ,
      shared,
      managers,
      clock
    )

    def seeded(rows: Vector[Schedules.Legacy]): Unit = state.set(ordered(state.get() ++ rows))

    def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.View]] = delegate.listed(goal)
    def set(asked: Asked)(using Creator): Either[Problems, Schedules.View] = delegate.set(asked)
    def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, Removal] = delegate.removed(goal, sweep)
    def converted(using Creator): Either[Problems, Vector[Converted]] = delegate.converted

  private def ordered(rows: Vector[Schedules.Legacy]): Vector[Schedules.Legacy] =
    rows.sortBy(found => (found.goal, found.sweep.ordinal))

  final private class Implementation(
      legacy: Legacy,
      shared: SharedTransactor,
      managers: ManagerService,
      clock: Clock
  ) extends ScheduleService:
    private def now: Manager.Time = Manager.Time.at(clock)

    def listed(goal: Option[Goal.Slug]): Either[Problems, Vector[Schedules.View]] =
      for
        all <- managers.listed
        watchers = all.filter(found => found.kind == Schedules.kind && goal.forall(found.goal.contains))
        views <- watchers.foldLeft[Either[Problems, Vector[Schedules.View]]](Right(Vector.empty)) { (before, found) =>
          before.flatMap(done => managers.items(found.id, Set.empty).map(items => done ++ Schedules.view(found, items)))
        }
        rows <- legacy.listed(goal)
      yield views ++ rows.map(Schedules.legacy)

    def set(asked: Asked)(using Creator): Either[Problems, Schedules.View] = shared.atomically {
      val id = Schedules.watcher(asked.goal)
      val on = Words.on(asked.enabled)
      for
        cron <- Cron.checked(asked.cron, Manager.Time.firing(now), asked.least)
        existing <- present(id)
        written <- existing match
          case None =>
            for
              created <- managers.create(
                ManagerService.Created(
                  id,
                  Schedules.kind,
                  Some(asked.goal),
                  Manager.State.Paused,
                  Manager.PauseRuns(literal = false),
                  Manager.Config.empty
                    .modify(_.sweeps)
                    .setTo(Some(if on then Vector(asked.sweep.wire) else Vector.empty))
                    .modify(_.budgetUsd)
                    .setTo(asked.budget),
                  Some(asked.cron),
                  cron.next(Manager.Time.firing(now))
                )
              )
              _ <- managers.appended(
                Manager.Event.Written(id, None, None, Manager.Event.Kind.Paused, Words.created(asked))
              )
            yield created
          case Some(found) =>
            val sweeps = Schedules.Sweep.values.toVector.filter(sweep =>
              if sweep == asked.sweep then on else Schedules.Sweep.of(found.config).contains(sweep)
            )
            val next =
              if found.cron.contains(asked.cron) && found.nextTick.isDefined then found.nextTick
              else cron.next(Manager.Time.firing(now))
            for
              configured <- managers.configured(
                id,
                found.config
                  .modify(_.sweeps)
                  .setTo(Some(sweeps.map(_.wire)))
                  .modify(_.budgetUsd)
                  .setTo(asked.budget.orElse(found.config.budgetUsd)),
                Some(asked.cron),
                next
              )
              _ <- if on then Right(()) else cancelled(configured, asked.sweep, Words.off)
              _ <- managers.appended(
                Manager.Event.Written(id, None, None, Manager.Event.Kind.Hinted, Words.set(asked, sweeps))
              )
            yield configured
        _ <- legacy.removed(asked.goal, asked.sweep)
        items <- managers.items(id, Set.empty)
      yield Schedules
        .view(written, items)
        .find(_.sweep == asked.sweep)
        .getOrElse(
          Schedules.View(
            goal = asked.goal,
            sweep = asked.sweep,
            cron = Some(asked.cron),
            enabled = Manager.Config.Flag(literal = false),
            budget = asked.budget,
            next = None,
            lastRun = None,
            lastRunAt = None,
            note = Schedules.Note("off: the watcher does not run this sweep"),
            source = Schedules.Source.Watcher
          )
        )
    }

    def removed(goal: Goal.Slug, sweep: Schedules.Sweep): Either[Problems, Removal] = shared.atomically {
      val id = Schedules.watcher(goal)
      for
        old <- legacy.removed(goal, sweep)
        existing <- present(id)
        fromWatcher <- existing.filter(found => Schedules.Sweep.of(found.config).contains(sweep)) match
          case None        => Right(Removal.Kept)
          case Some(found) =>
            val rest = Schedules.Sweep.of(found.config).filterNot(_ == sweep)
            for
              configured <- managers.configured(
                id,
                found.config.modify(_.sweeps).setTo(Some(rest.map(_.wire))),
                found.cron,
                found.nextTick
              )
              _ <- cancelled(configured, sweep, Words.removed)
              _ <- managers.appended(
                Manager.Event.Written(id, None, None, Manager.Event.Kind.Hinted, Words.gone(sweep, rest))
              )
            yield Removal.Removed
      yield if old == Removal.Removed || fromWatcher == Removal.Removed then Removal.Removed else Removal.Kept
    }

    def converted(using Creator): Either[Problems, Vector[Converted]] =
      legacy.goals.flatMap(goals =>
        goals.foldLeft[Either[Problems, Vector[Converted]]](Right(Vector.empty)) { (before, goal) =>
          before.flatMap(done => convert(goal).map(done ++ _))
        }
      )

    private def convert(goal: Goal.Slug)(using Creator): Either[Problems, Option[Converted]] = shared.atomically {
      val id = Schedules.watcher(goal)
      legacy.taken(goal).flatMap { rows =>
        if rows.isEmpty then Right(None)
        else
          for
            existing <- present(id)
            plan = Schedules.migrate(
              existing.map(found => Schedules.Existing(found.config, found.cron, found.nextTick)),
              rows,
              Manager.Time.firing(now)
            )
            _ <- existing match
              case None =>
                managers.create(
                  ManagerService.Created(
                    id,
                    Schedules.kind,
                    Some(goal),
                    Manager.State.Paused,
                    Manager.PauseRuns(literal = false),
                    plan.config,
                    plan.cron,
                    plan.next
                  )
                )
              case Some(_) => managers.configured(id, plan.config, plan.cron, plan.next)
            _ <- managers.appended(
              Manager.Event.Written(
                id,
                None,
                None,
                Manager.Event.Kind.Migrated,
                Words.migrated(rows.size, existing.isEmpty, plan.notes)
              )
            )
          yield Some(
            Converted(
              goal,
              id,
              if existing.isEmpty then Watcher.New else Watcher.Existing,
              Count.of(rows.size)
            )
          )
      }
    }

    private def present(id: Manager.Id): Either[Problems, Option[Manager]] =
      managers.found(id) match
        case Right(found)                                                              => Right(Some(found))
        case Left(problems) if problems.toVector.forall(_.outcome == Outcome.NotFound) => Right(None)
        case Left(problems)                                                            => Left(problems)

    private def cancelled(
        manager: Manager,
        sweep: Schedules.Sweep,
        why: Manager.Item.Outcome
    ): Either[Problems, Unit] =
      manager.goal.fold[Either[Problems, Unit]](Right(())) { goal =>
        managers
          .itemFor(Manager.Item.Key(manager.id, sweep.item, Manager.Item.Target.lift.carried(goal)))
          .flatMap {
            case Some(item) if item.status == Manager.Item.Status.Pending || item.status == Manager.Item.Status.Held =>
              managers
                .transition(
                  item.id,
                  item.status,
                  Manager.Item.Change
                    .of(item)
                    .modify(_.status)
                    .setTo(Manager.Item.Status.Cancelled)
                    .modify(_.hold)
                    .setTo(None)
                    .modify(_.outcome)
                    .setTo(Some(why)),
                  Manager.Item.Status.Move.Proceed
                )
                .map(_ => ())
            case Some(_) | None => Right(())
          }
      }

  private object Words extends Newtype[String, Pure]:
    private[ScheduleService] def on(flag: Manager.Config.Flag): Boolean = Flags.on(flag)
    private[ScheduleService] def off: Manager.Item.Outcome = Manager.Item.Outcome("its schedule was turned off")
    private[ScheduleService] def removed: Manager.Item.Outcome = Manager.Item.Outcome("its schedule was removed")
    private[ScheduleService] def created(asked: Asked): Manager.Event.Text =
      event(
        s"created paused by the goal's ${text(asked.sweep.wire)} schedule (cron `${text(asked.cron)}`): " +
          "resume it for its sweeps to fire"
      )
    private[ScheduleService] def set(asked: Asked, sweeps: Vector[Schedules.Sweep]): Manager.Event.Text =
      event(
        s"the goal's ${text(asked.sweep.wire)} schedule set: cron `${text(asked.cron)}`, " +
          s"${if on(asked.enabled) then "on" else "off"}; sweeps ${listed(sweeps)}"
      )
    private[ScheduleService] def gone(sweep: Schedules.Sweep, rest: Vector[Schedules.Sweep]): Manager.Event.Text =
      event(s"the goal's ${text(sweep.wire)} schedule removed; sweeps ${listed(rest)}")
    private[ScheduleService] def migrated(
        rows: Int,
        created: Boolean,
        notes: Vector[Schedules.Note]
    ): Manager.Event.Text =
      event(
        s"$rows goal schedule(s) moved into this watcher" +
          (if created then " (created paused: resume it for them to fire)" else "") +
          (if notes.isEmpty then "" else s": ${notes.map(text(_)).mkString("; ")}")
      )
    private def listed(sweeps: Vector[Schedules.Sweep]): String =
      if sweeps.isEmpty then "none" else sweeps.map(sweep => text(sweep.wire)).mkString(", ")
    private def event(raw: String): Manager.Event.Text = Manager.Event.Text.lift.carried(carry(raw))
    private def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

  private object Flags extends Newtype[Boolean, Pure]:
    private[ScheduleService] def on(flag: Manager.Config.Flag): Boolean = unwrap(lift.carried(flag))
