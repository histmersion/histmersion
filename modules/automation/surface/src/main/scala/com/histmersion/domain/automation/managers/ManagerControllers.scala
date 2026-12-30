package com.histmersion
package domain.automation.managers

import api.automation.agents.RunInfo
import api.automation.approvals.Approval as WireApproval
import api.automation.goals.Goal as WireGoal
import api.automation.managers.ManagerInfo
import api.kernel.creator.Creation
import domain.automation.agents.{Engine, RunControllers}
import domain.automation.goals.GoalControllers
import domain.automation.managers.hints.{HintBook, HintEffect, HintReading}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import operations.registry.{Caller, RequestedCreator}
import util.database.SharedTransactor
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.Locale

final class ManagerControllers(
    managers: ManagerService,
    steering: Steering,
    book: HintBook,
    schedules: ScheduleService,
    goals: GoalControllers,
    runs: Option[RunControllers],
    transaction: SharedTransactor,
    limits: ManagerControllers.Limits,
    readouts: ManagerControllers.Readouts
):
  def list: Either[Problems, ManagerInfo.List] =
    for
      found <- managers.listed
      read <- readouts.of(found)
      shown <- ManagerControllers.all(found)(manager => shownWith(manager, read))
    yield ManagerInfo.List(shown)

  def show(id: ManagerInfo.Id): Either[Problems, ManagerInfo.Detail] =
    for
      manager <- managers.found(ManagerControllers.manager(id))
      info <- shown(manager)
      open <- managers.items(manager.id, Steering.open)
      hints <- managers.hints(manager.id, Manager.Hint.Listed.Live)
      events <- managers.events(manager.id, None, Manager.Event.Limit.lift.carried(limits.page))
    yield ManagerInfo.Detail(
      manager = info,
      current = open
        .sorted(using Manager.Item.listed)
        .take(ManagerControllers.Limits.size(limits.page))
        .map(marked),
      hints = hints.map(ManagerControllers.hint),
      events = events.map(ManagerControllers.event)
    )

  def create(asked: ManagerInfo.Create, caller: Caller): Either[Problems, ManagerInfo] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      made <- steering.create(
        Steering.Create(
          kind = ManagerKindDefinition.Kind.lift.carried(asked.kind),
          goal = asked.goal.map(Goal.Slug.lift.carried(_)),
          settings = asked.settings.getOrElse(Vector.empty).map(Manager.Config.Spec.lift.carried(_)),
          state =
            if asked.active.contains(ManagerInfo.Flag(literal = true)) then Manager.State.Active
            else Manager.State.Paused,
          cron = asked.cron.map(Cron.Text.lift.carried(_)),
          least = limits.least
        )
      )(using creator)
      info <- shown(made)
    yield info

  def update(id: ManagerInfo.Id, asked: ManagerInfo.Update): Either[Problems, ManagerInfo] =
    steering
      .update(
        ManagerControllers.manager(id),
        Steering.Update(
          settings = asked.settings.map(_.map(Manager.Config.Spec.lift.carried(_))),
          cron = asked.cron.map(Cron.Text.lift.carried(_)),
          least = limits.least
        )
      )
      .flatMap(shown)

  def delete(id: ManagerInfo.Id, caller: Caller): Either[Problems, ManagerInfo.Deleted] =
    for
      creator <- RequestedCreator.of(caller)
      gone <- steering.delete(ManagerControllers.manager(id))(using creator)
    yield ManagerInfo.Deleted(ManagerInfo.Id.lift.carried(gone))

  def act(
      id: ManagerInfo.Id,
      action: Steering.Action,
      withRuns: Option[ManagerInfo.Flag],
      caller: Caller
  ): Either[Problems, ManagerInfo] =
    for
      creator <- RequestedCreator.of(caller)
      moved <- steering.act(
        ManagerControllers.manager(id),
        action,
        Manager.PauseRuns.lift.carried(withRuns.getOrElse(ManagerInfo.Flag(literal = false)))
      )(using creator)
      info <- shown(moved)
    yield info

  def items(
      id: ManagerInfo.Id,
      status: Option[ManagerInfo.Status],
      offset: Option[ManagerInfo.Count],
      limit: Option[ManagerInfo.Count]
  ): Either[Problems, ManagerInfo.ItemPage] =
    val from = offset.fold(Steering.Count.first)(Steering.Count.lift.carried(_))
    val size = ManagerControllers.Limits.bounded(limit, limits)
    for
      statuses <- status.fold[Either[Problems, Set[Manager.Item.Status]]](Right(Set.empty))(word =>
        ManagerControllers.status(word).map(Set(_))
      )
      page <- steering.page(ManagerControllers.manager(id), statuses, from = from, size = size)
    yield ManagerInfo.ItemPage(
      items = page.items.map(marked),
      total = ManagerInfo.Count.lift.carried(page.total),
      offset = ManagerInfo.Count.lift.carried(from),
      limit = ManagerInfo.Count.lift.carried(size)
    )

  def add(id: ManagerInfo.Id, asked: ManagerInfo.Add): Either[Problems, ManagerInfo.Added] =
    steering
      .add(
        ManagerControllers.manager(id),
        Steering.Add(
          item = ManagerKindDefinition.Item.lift.carried(asked.kind),
          targets = asked.targets.map(Manager.Item.Target.lift.carried(_)),
          priority = asked.priority.map(Manager.Item.Priority.lift.carried(_))
        )
      )
      .map(found => ManagerControllers.added(found, marked))

  def enqueue(asked: ManagerInfo.Enqueue): Either[Problems, ManagerInfo.Added] =
    steering
      .enqueue(
        Steering.Enqueue(
          item = ManagerKindDefinition.Item.lift.carried(asked.kind),
          targets = asked.targets.map(Manager.Item.Target.lift.carried(_)),
          goal = asked.goal.map(Goal.Slug.lift.carried(_)),
          priority = asked.priority.map(Manager.Item.Priority.lift.carried(_))
        )
      )
      .map(found => ManagerControllers.added(found, marked))

  def patch(
      id: ManagerInfo.Id,
      item: ManagerInfo.ItemId,
      asked: ManagerInfo.Patch,
      caller: Caller
  ): Either[Problems, ManagerInfo.Item] =
    for
      creator <- RequestedCreator.of(caller)
      patch <- ManagerControllers.patch(asked)
      written <- steering.patch(ManagerControllers.manager(id), Manager.Item.Id.lift.carried(item), patch)(using
        creator
      )
    yield marked(written)

  private def marked(item: Manager.Item): ManagerInfo.Item = ManagerControllers.item(item, steering.marks(item))

  def hints(id: ManagerInfo.Id, all: Option[ManagerInfo.Flag]): Either[Problems, ManagerInfo.Hints] =
    managers
      .hints(
        ManagerControllers.manager(id),
        if all.contains(ManagerInfo.Flag(literal = true)) then Manager.Hint.Listed.Every else Manager.Hint.Listed.Live
      )
      .map(found => ManagerInfo.Hints(found.map(ManagerControllers.hint)))

  def hint(id: ManagerInfo.Id, asked: ManagerInfo.HintAdd, caller: Caller): Either[Problems, ManagerInfo.HintAdded] =
    val suggested = asked.suggest.contains(ManagerInfo.Flag(literal = true))
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      effect <- asked.effect.fold[Either[Problems, Option[Manager.Hint.Effect]]](Right(None))(found =>
        ManagerControllers.effect(found).map(Some(_))
      )
      _ <-
        if suggested && effect.nonEmpty then ManagerControllers.refused(ManagerControllers.Refused.Suggested)
        else Right(())
      added <- book.add(
        HintBook.Asked(
          manager = ManagerControllers.manager(id),
          text = Manager.Hint.Text.lift.carried(asked.text),
          item = asked.item.map(Manager.Item.Id.lift.carried(_)),
          effect = effect,
          standing =
            if asked.once.contains(ManagerInfo.Flag(literal = true)) then Manager.Hint.Standing.Once
            else Manager.Hint.Standing.Standing,
          author = asked.author.fold(ManagerControllers.Words.person)(Manager.Hint.Author.lift.carried(_)),
          by = if asked.propose.contains(ManagerInfo.Flag(literal = true)) then HintEffect.By.Model
          else HintEffect.By.Person
        )
      )(using creator)
      run <-
        if suggested then suggest(added.hint, caller)(using creator).map(Some(_))
        else Right(None)
    yield ManagerInfo.HintAdded(
      hint = ManagerControllers.hint(added.hint),
      outcome = ManagerControllers.Words.outcome(added.outcome, run.nonEmpty),
      approval = added.outcome match
        case HintBook.Effected.Proposed(approval)                   => Some(WireApproval.Id.lift.carried(approval))
        case HintBook.Effected.Noted | HintBook.Effected.Applied(_) => None
      ,
      run = run
    )

  def retire(id: ManagerInfo.Id, hint: ManagerInfo.HintId): Either[Problems, ManagerInfo.HintRetired] =
    book
      .retired(ManagerControllers.manager(id), Manager.Hint.Id.lift.carried(hint))
      .map(found => ManagerInfo.HintRetired(ManagerControllers.hint(found)))

  def events(
      id: ManagerInfo.Id,
      before: Option[ManagerInfo.EventId],
      limit: Option[ManagerInfo.Count]
  ): Either[Problems, ManagerInfo.EventPage] =
    val size = ManagerControllers.Limits.bounded(limit, limits)
    managers
      .events(
        ManagerControllers.manager(id),
        before.map(Manager.Event.Id.lift.carried(_)),
        Manager.Event.Limit.lift.carried(size)
      )
      .map(found =>
        ManagerInfo.EventPage(
          events = found.map(ManagerControllers.event),
          before = Option
            .when(found.size >= ManagerControllers.Limits.size(size))(found.lastOption.map(_.id))
            .flatten
            .map(ManagerInfo.EventId.lift.carried(_))
        )
      )

  def schedules(goal: Option[WireGoal.Slug]): Either[Problems, ManagerInfo.Schedules] =
    schedules
      .listed(goal.map(Goal.Slug.lift.carried(_)))
      .map(found => ManagerInfo.Schedules(found.map(ManagerControllers.schedule)))

  def schedule(
      goal: WireGoal.Slug,
      sweep: ManagerInfo.Sweep,
      asked: ManagerInfo.ScheduleSet,
      caller: Caller
  ): Either[Problems, ManagerInfo.Schedule] =
    for
      creator <- RequestedCreator.of(caller)
      chosen <- ManagerControllers.sweep(sweep)
      view <- schedules.set(
        ScheduleService.Asked(
          goal = Goal.Slug.lift.carried(goal),
          sweep = chosen,
          cron = Cron.Text.lift.carried(asked.cron),
          enabled = Manager.Config.Flag.lift.carried(asked.enabled.getOrElse(ManagerInfo.Flag(literal = true))),
          budget = asked.budgetUsd.map(Manager.Config.Usd.lift.carried(_)),
          least = limits.least
        )
      )(using creator)
    yield ManagerControllers.schedule(view)

  def unschedule(goal: WireGoal.Slug, sweep: ManagerInfo.Sweep): Either[Problems, ManagerInfo.ScheduleRemoved] =
    for
      chosen <- ManagerControllers.sweep(sweep)
      removal <- schedules.removed(Goal.Slug.lift.carried(goal), chosen)
    yield ManagerInfo.ScheduleRemoved(
      goal = goal,
      sweep = sweep,
      removed = ManagerControllers.Flags.removed(removal)
    )

  def area(asked: ManagerInfo.Area, caller: Caller): Either[Problems, ManagerInfo.AreaCreated] =
    val slug = Goal.Slug.lift.carried(asked.slug)
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      _ <- goals.get(asked.slug) match
        case Right(_) => ManagerControllers.refused(ManagerControllers.Refused.Exists(asked.slug))
        case Left(problems) if problems.toVector.forall(_.outcome == Outcome.NotFound) => Right(())
        case Left(problems)                                                            => Left(problems)
      made <- transaction.atomically {
        for
          goal <- goals.put(asked.slug, asked.goal, caller)
          run <-
            if asked.plan.contains(ManagerInfo.Flag(literal = true)) then
              planned(asked.slug, caller)(using creator).map(Some(_))
            else Right(None)
          seed <-
            if asked.seed.contains(ManagerInfo.Flag(literal = true)) then
              opened(slug, ManagerControllers.Words.seed, Vector.empty)(using creator)
                .flatMap(manager =>
                  steering
                    .add(
                      manager.id,
                      Steering
                        .Add(ManagerControllers.Words.propose, Vector(Manager.Item.Target.lift.carried(slug)), None)
                    )
                    .map(_ => Some(manager))
                )
            else Right(None)
          watch <- asked.watch.fold[Either[Problems, Option[Manager]]](Right(None))(specs =>
            opened(slug, Schedules.kind, specs.map(Manager.Config.Spec.lift.carried(_)))(using creator)
              .flatMap(manager =>
                ManagerControllers
                  .all(Schedules.Sweep.of(steering.effective(manager)))(sweep =>
                    steering.add(
                      manager.id,
                      Steering.Add(
                        sweep.item,
                        Vector(Manager.Item.Target.lift.carried(slug)),
                        Some(Manager.Item.Priority.none)
                      )
                    )
                  )
                  .map(_ => Some(manager))
              )
          )
        yield (goal, run, seed, watch)
      }
      (goal, run, seed, watch) = made
      seeded <- seed.fold[Either[Problems, Option[ManagerInfo]]](Right(None))(found =>
        managers.found(found.id).flatMap(shown).map(Some(_))
      )
      watched <- watch.fold[Either[Problems, Option[ManagerInfo]]](Right(None))(found =>
        managers.found(found.id).flatMap(shown).map(Some(_))
      )
    yield ManagerInfo.AreaCreated(goal = goal, run = run, seed = seeded, watch = watched)

  private def opened(goal: Goal.Slug, kind: ManagerKindDefinition.Kind, specs: Vector[Manager.Config.Spec])(using
      Creator
  ): Either[Problems, Manager] =
    steering.create(
      Steering.Create(
        kind = kind,
        goal = Some(goal),
        settings = specs,
        state = Manager.State.Paused,
        cron = None,
        least = limits.least
      )
    )

  private def planned(slug: WireGoal.Slug, caller: Caller)(using Creator): Either[Problems, RunInfo.Id] =
    available.flatMap(found =>
      found
        .start(
          RunInfo.Start(
            pipeline = RunInfo.Pipeline("plan-goal"),
            target = RunInfo.Target.lift.carried(slug),
            params = None,
            dryRun = None,
            model = None,
            budgetUsd = None,
            budgetTokens = None,
            acquireItem = None,
            goal = Some(RunInfo.Goal.lift.carried(slug)),
            parent = None,
            createdBy = None,
            via = None,
            fix = None,
            rounds = None,
            title = None,
            kind = None,
            query = None,
            topics = None,
            tags = None,
            modelFor = None
          ),
          caller.principal
        )
        .map(_.id)
    )

  private def suggest(hint: Manager.Hint, caller: Caller)(using Creator): Either[Problems, RunInfo.Id] =
    available.flatMap(found =>
      found
        .start(
          RunInfo.Start(
            pipeline = RunInfo.Pipeline.lift.carried(HintReading.definition.id),
            target = RunInfo.Target.lift.carried(hint.manager),
            params = Some(ManagerControllers.Words.hinted(hint.id)),
            dryRun = None,
            model = None,
            budgetUsd = None,
            budgetTokens = None,
            acquireItem = None,
            goal = None,
            parent = None,
            createdBy = None,
            via = None,
            fix = None,
            rounds = None,
            title = None,
            kind = None,
            query = None,
            topics = None,
            tags = None,
            modelFor = None
          ),
          caller.principal
        )
        .map(_.id)
    )

  private def available: Either[Problems, RunControllers] =
    runs.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))

  private def shown(manager: Manager): Either[Problems, ManagerInfo] =
    readouts.of(Vector(manager)).flatMap(read => shownWith(manager, read))

  private def shownWith(manager: Manager, read: ManagerControllers.Readouts.Read): Either[Problems, ManagerInfo] =
    steering
      .summary(manager)
      .map(summary => ManagerControllers.wire(manager, steering.effective(manager), summary, read))

object ManagerControllers:
  final case class Limits(page: Steering.Count, most: Steering.Count, least: Duration)

  trait Readouts:
    def today(managers: Vector[Manager.Id]): Either[Problems, Map[Manager.Id, Readouts.Today]]
    def backlogs(managers: Vector[Manager]): Either[Problems, Map[Manager.Id, ManagerInfo.Backlog]]

    def of(managers: Vector[Manager]): Either[Problems, Readouts.Read] =
      for
        spent <- today(managers.map(_.id))
        waiting <- backlogs(managers)
      yield Readouts.Read(spent, waiting)

  object Readouts:
    final case class Today(spent: ManagerInfo.Spent, tokens: ManagerInfo.Tokens) derives CanEqual

    object Today:
      def none: Today = Today(ManagerInfo.Spent.none, ManagerInfo.Tokens.none)

    final case class Read(today: Map[Manager.Id, Today], backlogs: Map[Manager.Id, ManagerInfo.Backlog])

    def none: Readouts = new Readouts:
      def today(managers: Vector[Manager.Id]): Either[Problems, Map[Manager.Id, Today]] = Right(Map.empty)
      def backlogs(managers: Vector[Manager]): Either[Problems, Map[Manager.Id, ManagerInfo.Backlog]] =
        Right(Map.empty)

  object Limits:
    private[managers] def size(size: Steering.Count): Int = Steering.Count.number(size)
    private[managers] def bounded(asked: Option[ManagerInfo.Count], limits: Limits): Steering.Count =
      asked.fold(limits.page)(found =>
        Steering.Count.of(
          Steering.Count.number(Steering.Count.lift.carried(found)).max(1).min(size(limits.most).max(1))
        )
      )

  final class EngineRuns(runs: RunControllers) extends Steering.Runs:
    def controlled(run: EntityId[RunJobs.Row], action: Engine.Action)(using Creator): Either[Problems, Unit] =
      runs.control(RunInfo.Id.lift.carried(run), action, RunInfo.Resume(None, None)).map(_ => ())

  enum Refused extends Problem derives CanEqual:
    case Status(word: ManagerInfo.Status)
    case Action(word: ManagerInfo.Action)
    case Sweep(word: ManagerInfo.Sweep)
    case Suggested
    case Exists(slug: WireGoal.Slug)

    def outcome: Outcome = this match
      case Status(_) | Action(_) | Sweep(_) | Suggested => Outcome.Usage
      case Exists(_)                                    => Outcome.Conflict

  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def manager(id: ManagerInfo.Id): Manager.Id = Manager.Id.lift.carried(id)

  private def status(word: ManagerInfo.Status): Either[Problems, Manager.Item.Status] =
    Manager.Item.Status
      .read(Manager.Item.Status.Wire.lift.carried(word))
      .toRight(NonEmptyVector.one(Refused.Status(word)))

  private def sweep(word: ManagerInfo.Sweep): Either[Problems, Schedules.Sweep] =
    Schedules.Sweep.read(Manager.Config.Sweep.lift.carried(word)).toRight(NonEmptyVector.one(Refused.Sweep(word)))

  private def patch(asked: ManagerInfo.Patch): Either[Problems, Steering.Patch] =
    Words.action(asked.action) match
      case Some(Words.Verb.Hold) =>
        Right(
          Steering.Patch.Hold(
            until = asked.until.map(Manager.Item.Hold.Until.lift.carried(_)),
            untilSource = asked.untilSource.map(Manager.Item.Hold.Source.lift.carried(_)),
            reason = asked.reason.map(Manager.Item.Hold.Reason.lift.carried(_))
          )
        )
      case Some(Words.Verb.Release) => Right(Steering.Patch.Release)
      case Some(Words.Verb.Skip)    =>
        Right(Steering.Patch.Skip(asked.reason.map(Manager.Item.Hold.Reason.lift.carried(_))))
      case Some(Words.Verb.Reopen)   => Right(Steering.Patch.Reopen)
      case Some(Words.Verb.Priority) =>
        asked.priority
          .map(found => Steering.Patch.Prioritise(Manager.Item.Priority.lift.carried(found)))
          .toRight(NonEmptyVector.one(Refused.Action(asked.action)))
      case None => refused(Refused.Action(asked.action))

  private def effect(asked: ManagerInfo.Effect): Either[Problems, Manager.Hint.Effect] =
    val config =
      if asked.settings.isEmpty then Right(None)
      else Manager.Config.parsed(asked.settings.map(Manager.Config.Spec.lift.carried(_))).map(Some(_))
    config.map(found =>
      Manager.Hint.Effect(
        action = Manager.Hint.Effect.Action.lift.carried(asked.action),
        targets = asked.targets.map(Manager.Hint.Effect.Target.lift.carried(_)),
        tag = asked.tag.map(Manager.Hint.Effect.Tag.lift.carried(_)),
        topic = asked.topic.map(Manager.Hint.Effect.Topic.lift.carried(_)),
        goal = asked.goal.map(Goal.Slug.lift.carried(_)),
        until = asked.until.map(Manager.Item.Hold.Until.lift.carried(_)),
        untilSource = asked.untilSource.map(Manager.Item.Hold.Source.lift.carried(_)),
        priority = asked.priority.map(Manager.Item.Priority.lift.carried(_)),
        config = found
      )
    )

  private def wire(
      manager: Manager,
      effective: Manager.Config,
      summary: Steering.Summary,
      read: Readouts.Read
  ): ManagerInfo =
    val today = read.today.getOrElse(manager.id, Readouts.Today.none)
    ManagerInfo(
      spentTodayUsd = today.spent,
      tokensToday = today.tokens,
      backlog = read.backlogs.get(manager.id),
      id = ManagerInfo.Id.lift.carried(manager.id),
      kind = ManagerInfo.Kind.lift.carried(manager.kind),
      goal = manager.goal.map(WireGoal.Slug.lift.carried(_)),
      state = ManagerInfo.State.lift.carried(manager.state.wire),
      pauseRuns = ManagerInfo.Flag.lift.carried(manager.pauseRuns),
      settings = Manager.Config.specs(manager.config).map(ManagerInfo.Spec.lift.carried(_)),
      effective = Manager.Config.specs(effective).map(ManagerInfo.Spec.lift.carried(_)),
      status = manager.status.map(ManagerInfo.Text.lift.carried(_)),
      cron = manager.cron.map(ManagerInfo.Cron.lift.carried(_)),
      nextTick = manager.nextTick.map(ManagerInfo.At.lift.carried(_)),
      createdAt = ManagerInfo.At.lift.carried(manager.created),
      updatedAt = ManagerInfo.At.lift.carried(manager.updated),
      creator = RequestedCreator.creation(manager.creator),
      counts = ManagerInfo.Counts(
        byStatus = summary.byStatus.map(tally),
        byKind = summary.byKind.map(kind =>
          ManagerInfo.KindTally(
            kind = ManagerInfo.ItemKind.lift.carried(kind.kind),
            work = Words.work(kind.work),
            tallies = kind.tallies.map(tally),
            total = ManagerInfo.Count.lift.carried(kind.total)
          )
        ),
        total = ManagerInfo.Count.lift.carried(summary.total),
        inFlight = ManagerInfo.Count.lift.carried(summary.inFlight)
      ),
      lastEvent = summary.last.map(event)
    )

  private def tally(found: Steering.Tally): ManagerInfo.Tally =
    ManagerInfo.Tally(ManagerInfo.Status.lift.carried(found.status.wire), ManagerInfo.Count.lift.carried(found.count))

  private def item(item: Manager.Item, marks: Vector[ManagerKindDefinition.Mark]): ManagerInfo.Item =
    ManagerInfo.Item(
      id = ManagerInfo.ItemId.lift.carried(item.id),
      manager = ManagerInfo.Id.lift.carried(item.manager),
      kind = ManagerInfo.ItemKind.lift.carried(item.kind),
      target = ManagerInfo.Target.lift.carried(item.target),
      status = ManagerInfo.Status.lift.carried(item.status.wire),
      priority = ManagerInfo.Priority.lift.carried(item.priority),
      attempts = ManagerInfo.Count.lift.carried(item.attempts),
      failures = ManagerInfo.Count.lift.carried(item.failures),
      run = item.run.map(RunInfo.Id.lift.carried(_)),
      notBefore = item.notBefore.map(ManagerInfo.At.lift.carried(_)),
      hold = item.hold.map(hold =>
        ManagerInfo.Hold(
          until = hold.until.map(ManagerInfo.Text.lift.carried(_)),
          untilSource = hold.untilSource.map(ManagerInfo.Text.lift.carried(_)),
          reason = ManagerInfo.Text.lift.carried(hold.reason),
          hint = hold.hint.map(ManagerInfo.HintId.lift.carried(_)),
          untilApproval = hold.untilApproval.map(WireApproval.Id.lift.carried(_)),
          focus = hold.focus.map(ManagerInfo.Text.lift.carried(_))
        )
      ),
      outcome = item.outcome.map(ManagerInfo.Text.lift.carried(_)),
      origin = ManagerInfo.Text.lift.carried(item.origin.wire),
      marks = marks.map(mark =>
        ManagerInfo.Mark(ManagerInfo.Text.lift.carried(mark.label), ManagerInfo.Text.lift.carried(mark.text))
      ),
      createdAt = ManagerInfo.At.lift.carried(item.created),
      updatedAt = ManagerInfo.At.lift.carried(item.updated)
    )

  private def event(event: Manager.Event): ManagerInfo.Event =
    ManagerInfo.Event(
      id = ManagerInfo.EventId.lift.carried(event.id),
      item = event.item.map(ManagerInfo.ItemId.lift.carried(_)),
      run = event.run.map(RunInfo.Id.lift.carried(_)),
      at = ManagerInfo.At.lift.carried(event.at),
      kind = ManagerInfo.Text.lift.carried(event.kind.wire),
      text = ManagerInfo.Text.lift.carried(event.text)
    )

  private def hint(hint: Manager.Hint): ManagerInfo.Hint =
    ManagerInfo.Hint(
      id = ManagerInfo.HintId.lift.carried(hint.id),
      item = hint.item.map(ManagerInfo.ItemId.lift.carried(_)),
      text = ManagerInfo.Text.lift.carried(hint.text),
      effect = hint.effect.map(found =>
        ManagerInfo.Effect(
          action = ManagerInfo.Action.lift.carried(found.action),
          targets = found.targets.map(ManagerInfo.Target.lift.carried(_)),
          tag = found.tag.map(ManagerInfo.Text.lift.carried(_)),
          topic = found.topic.map(ManagerInfo.Text.lift.carried(_)),
          goal = found.goal.map(WireGoal.Slug.lift.carried(_)),
          until = found.until.map(ManagerInfo.Text.lift.carried(_)),
          untilSource = found.untilSource.map(ManagerInfo.Text.lift.carried(_)),
          priority = found.priority.map(ManagerInfo.Priority.lift.carried(_)),
          settings = found.config.fold(Vector.empty)(Manager.Config.specs).map(ManagerInfo.Spec.lift.carried(_))
        )
      ),
      author = ManagerInfo.Text.lift.carried(hint.author),
      once = Flags.once(hint.standing),
      createdAt = ManagerInfo.At.lift.carried(hint.created),
      retiredAt = hint.retired.map(ManagerInfo.At.lift.carried(_)),
      creator = RequestedCreator.creation(hint.creator)
    )

  private def schedule(view: Schedules.View): ManagerInfo.Schedule =
    ManagerInfo.Schedule(
      goal = WireGoal.Slug.lift.carried(view.goal),
      sweep = ManagerInfo.Sweep.lift.carried(view.sweep.wire),
      cron = view.cron.map(ManagerInfo.Cron.lift.carried(_)),
      enabled = ManagerInfo.Flag.lift.carried(view.enabled),
      budgetUsd = view.budget.map(ManagerInfo.Usd.lift.carried(_)),
      next = view.next.map(ManagerInfo.At.lift.carried(_)),
      lastRun = view.lastRun.map(RunInfo.Id.lift.carried(_)),
      lastRunAt = view.lastRunAt.map(ManagerInfo.At.lift.carried(_)),
      note = ManagerInfo.Text.lift.carried(view.note),
      source = Words.source(view.source)
    )

  private def added(found: Steering.Added, marked: Manager.Item => ManagerInfo.Item): ManagerInfo.Added =
    ManagerInfo.Added(
      manager = ManagerInfo.Id.lift.carried(found.manager),
      items = found.items.map(marked),
      skipped = found.skipped.map(skipped =>
        ManagerInfo.Skipped(
          ManagerInfo.Target.lift.carried(skipped.target),
          ManagerInfo.Text.lift.carried(skipped.reason)
        )
      )
    )

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for
        kept <- done
        next <- step(value)
      yield kept :+ next
    )

  private object Words extends Newtype[String, Pure]:
    enum Verb derives CanEqual:
      case Hold, Release, Skip, Reopen, Priority

    private[ManagerControllers] def action(word: ManagerInfo.Action): Option[Verb] =
      unwrap(lift.carried(word)).trim.toLowerCase(Locale.ROOT) match
        case "hold"                    => Some(Verb.Hold)
        case "release"                 => Some(Verb.Release)
        case "skip"                    => Some(Verb.Skip)
        case "reopen"                  => Some(Verb.Reopen)
        case "priority" | "prioritise" => Some(Verb.Priority)
        case _                         => None
    private[ManagerControllers] def person: Manager.Hint.Author = Manager.Hint.Author.lift.carried(carry("person"))
    private[ManagerControllers] def seed: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("seed")
    private[ManagerControllers] def propose: ManagerKindDefinition.Item = ManagerKindDefinition.Item("propose-articles")
    private[ManagerControllers] def hinted(hint: Manager.Hint.Id): RunInfo.Document =
      RunInfo.Document.lift.carried(carry(s"{\"hint\":${Numbers.of(hint)}}"))
    private[ManagerControllers] def outcome(effected: HintBook.Effected, suggested: Boolean): ManagerInfo.Text =
      ManagerInfo.Text.lift.carried(
        carry(effected match
          case HintBook.Effected.Noted if suggested => "noted; the hint-effect workflow proposes its action"
          case HintBook.Effected.Noted              => "noted: its runs read it"
          case HintBook.Effected.Applied(count)     => s"applied to ${Numbers.count(count)} items"
          case HintBook.Effected.Proposed(_)        => "proposed: it applies when a person approves it")
      )
    private[ManagerControllers] def work(work: Steering.Work): ManagerInfo.Text =
      ManagerInfo.Text.lift.carried(carry(work match
        case Steering.Work.Run     => "run"
        case Steering.Work.Runless => "runless"
        case Steering.Work.Unknown => "unknown"))
    private[ManagerControllers] def source(source: Schedules.Source): ManagerInfo.Text =
      ManagerInfo.Text.lift.carried(carry(source match
        case Schedules.Source.Watcher => "watcher"
        case Schedules.Source.Legacy  => "legacy"))

  private object Flags extends Newtype[Boolean, Pure]:
    private[ManagerControllers] def removed(removal: ScheduleService.Removal): ManagerInfo.Flag = removal match
      case ScheduleService.Removal.Removed => flag(on = true)
      case ScheduleService.Removal.Kept    => flag(on = false)
    private[ManagerControllers] def once(standing: Manager.Hint.Standing): ManagerInfo.Flag = standing match
      case Manager.Hint.Standing.Once     => flag(on = true)
      case Manager.Hint.Standing.Standing => flag(on = false)
    private def flag(on: Boolean): ManagerInfo.Flag = ManagerInfo.Flag.lift.carried(carry(on))

  private object Numbers extends Newtype[Long, Pure]:
    private[ManagerControllers] def of(hint: Manager.Hint.Id): Long = unwrap(lift.carried(hint))
    private[ManagerControllers] def count(count: HintBook.Count): Long = Counts.of(count).toLong

  private object Counts extends Newtype[Int, Pure]:
    private[ManagerControllers] def of(count: HintBook.Count): Int = unwrap(lift.carried(count))
