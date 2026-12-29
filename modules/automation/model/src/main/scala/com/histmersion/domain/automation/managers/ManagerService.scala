package com.histmersion
package domain.automation.managers

import domain.automation.goals.GoalService
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock

trait ManagerService:
  def listed: Either[Problems, Vector[Manager]]
  def found(id: Manager.Id): Either[Problems, Manager]
  def create(created: ManagerService.Created)(using Creator): Either[Problems, Manager]
  def ensure(created: ManagerService.Created)(using Creator): Either[Problems, Manager]
  def moved(
      id: Manager.Id,
      expected: Manager.State,
      to: Manager.State,
      pauseRuns: Manager.PauseRuns
  ): Either[Problems, Manager]
  def configured(
      id: Manager.Id,
      config: Manager.Config,
      cron: Option[Cron.Text],
      nextTick: Option[Cron.Time]
  ): Either[Problems, Manager]
  def scheduled(id: Manager.Id, nextTick: Option[Cron.Time]): Either[Problems, Manager]
  def noted(id: Manager.Id, status: Manager.StatusLine): Either[Problems, Manager]
  def deleted(id: Manager.Id): Either[Problems, Manager.Id]

  def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]]
  def itemsOf(managers: Set[Manager.Id], statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]]
  def unsettled: Either[Problems, Vector[Manager.Item]]
  def settled(kinds: Set[ManagerKindDefinition.Item], window: SettledItems.Window): Either[Problems, SettledItems]
  def item(id: Manager.Item.Id): Either[Problems, Manager.Item]
  def itemFor(key: Manager.Item.Key): Either[Problems, Option[Manager.Item]]
  def pace(since: Manager.Time): Either[Problems, Vector[Manager.Pace]]
  def add(added: Manager.Item.Added): Either[Problems, Manager.Item]
  def transition(
      id: Manager.Item.Id,
      expected: Manager.Item.Status,
      change: Manager.Item.Change,
      move: Manager.Item.Status.Move
  ): Either[Problems, Manager.Item]

  def appended(event: Manager.Event.Written): Either[Problems, Manager.Event]
  def events(
      manager: Manager.Id,
      before: Option[Manager.Event.Id],
      limit: Manager.Event.Limit
  ): Either[Problems, Vector[Manager.Event]]
  def pruned(before: Manager.Time): Either[Problems, Vector[Manager.Event.Id]]

  def hinted(hint: Manager.Hint.Written)(using Creator): Either[Problems, Manager.Hint]
  def retired(id: Manager.Hint.Id): Either[Problems, Manager.Hint]
  def hint(id: Manager.Hint.Id): Either[Problems, Manager.Hint]
  def hints(manager: Manager.Id, listed: Manager.Hint.Listed): Either[Problems, Vector[Manager.Hint]]
  def effected(id: Manager.Hint.Id, effect: Manager.Hint.Effect): Either[Problems, Manager.Hint]
  def live(manager: Manager.Id, item: Option[Manager.Item.Id]): Either[Problems, Vector[Manager.Hint]]
  def consumed(hints: Vector[Manager.Hint.Id], run: EntityId[RunJobs.Row]): Either[Problems, Vector[Manager.Hint.Id]]

object ManagerService:
  final case class Created(
      id: Manager.Id,
      kind: ManagerKindDefinition.Kind,
      goal: Option[Goal.Slug],
      state: Manager.State,
      pauseRuns: Manager.PauseRuns,
      config: Manager.Config,
      cron: Option[Cron.Text],
      nextTick: Option[Cron.Time]
  ) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case Missing(manager: Manager.Id)
    case Exists(manager: Manager.Id)
    case MissingItem(item: Manager.Item.Id)
    case MissingHint(hint: Manager.Hint.Id)
    case Raced(item: Manager.Item.Id, expected: Manager.Item.Status, found: Manager.Item.Status)
    case Moved(manager: Manager.Id, expected: Manager.State, found: Manager.State)
    case MissingGoal(goal: Goal.Slug)

    def outcome: Outcome = this match
      case Missing(_) | MissingItem(_) | MissingHint(_) | MissingGoal(_) => Outcome.NotFound
      case Exists(_) | Raced(_, _, _) | Moved(_, _, _)                   => Outcome.Conflict

  trait Goals:
    def known(slug: Goal.Slug): Either[Problems, Boolean]

  object Goals:
    def over(goals: GoalService): Goals = slug => goals.known(slug)

  trait Repository:
    def listed(using ReadTx): Either[Problems, Vector[Manager]]
    def found(id: Manager.Id)(using ReadTx): Either[Problems, Option[Manager]]
    def inserted(manager: Manager)(using WriteTx): Either[Problems, Boolean]
    def updated(manager: Manager)(using WriteTx): Either[Problems, Manager]
    def deleted(id: Manager.Id)(using WriteTx): Either[Problems, Boolean]
    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status])(using
        ReadTx
    ): Either[Problems, Vector[Manager.Item]]
    def itemsOf(managers: Set[Manager.Id], statuses: Set[Manager.Item.Status])(using
        ReadTx
    ): Either[Problems, Vector[Manager.Item]]
    def unsettled(using ReadTx): Either[Problems, Vector[Manager.Item]]
    def settled(kinds: Set[ManagerKindDefinition.Item], window: SettledItems.Window)(using
        ReadTx
    ): Either[Problems, SettledItems]
    def item(id: Manager.Item.Id)(using ReadTx): Either[Problems, Option[Manager.Item]]
    def itemFor(key: Manager.Item.Key)(using ReadTx): Either[Problems, Option[Manager.Item]]
    def pace(since: Manager.Time)(using ReadTx): Either[Problems, Vector[Manager.Pace]]
    def lockedItem(id: Manager.Item.Id)(using WriteTx): Either[Problems, Option[Manager.Item]]
    def insertedItem(added: Manager.Item.Added, at: Manager.Time)(using WriteTx): Either[Problems, Manager.Item]
    def changed(id: Manager.Item.Id, change: Manager.Item.Change, at: Manager.Time)(using
        WriteTx
    ): Either[Problems, Manager.Item]
    def appended(event: Manager.Event.Written, at: Manager.Time)(using WriteTx): Either[Problems, Manager.Event]
    def events(manager: Manager.Id, before: Option[Manager.Event.Id], limit: Manager.Event.Limit)(using
        ReadTx
    ): Either[Problems, Vector[Manager.Event]]
    def pruned(before: Manager.Time)(using WriteTx): Either[Problems, Vector[Manager.Event.Id]]
    def hinted(hint: Manager.Hint.Written, at: Manager.Time, creator: Creator)(using
        WriteTx
    ): Either[Problems, Manager.Hint]
    def hint(id: Manager.Hint.Id)(using ReadTx): Either[Problems, Option[Manager.Hint]]
    def hints(manager: Manager.Id, listed: Manager.Hint.Listed)(using ReadTx): Either[Problems, Vector[Manager.Hint]]
    def effected(id: Manager.Hint.Id, effect: Manager.Hint.Effect)(using
        WriteTx
    ): Either[Problems, Option[Manager.Hint]]
    def retired(id: Manager.Hint.Id, at: Manager.Time)(using WriteTx): Either[Problems, Option[Manager.Hint]]
    def live(manager: Manager.Id, item: Option[Manager.Item.Id])(using ReadTx): Either[Problems, Vector[Manager.Hint]]
    def used(hints: Vector[Manager.Hint.Id], run: EntityId[RunJobs.Row])(using
        WriteTx
    ): Either[Problems, Vector[Manager.Hint.Id]]

  def apply(transactor: Transactor, repository: Repository, goals: Goals, clock: Clock): ManagerService =
    Implementation(transactor, repository, goals, clock)

  private def refused[A](problem: Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def goalKnown(goals: Goals, goal: Option[Goal.Slug]): Either[Problems, Unit] =
    goal.fold(Right(()))(slug =>
      goals.known(slug).flatMap(known => if known then Right(()) else refused(Refused.MissingGoal(slug)))
    )

  private def stored(created: Created, at: Manager.Time, creator: Creator): Manager = Manager(
    id = created.id,
    kind = created.kind,
    goal = created.goal,
    state = created.state,
    pauseRuns = created.pauseRuns,
    config = created.config,
    status = None,
    cron = created.cron,
    nextTick = created.nextTick,
    created = at,
    updated = at,
    creator = creator
  )

  private def reopened(item: Manager.Item, added: Manager.Item.Added): Manager.Item.Change =
    Manager.Item.Change(
      status = Manager.Item.Status.Pending,
      run = None,
      evaluated = item.evaluated,
      notBefore = added.notBefore,
      hold = None,
      state = added.state,
      outcome = None,
      attempts = Manager.Item.Attempts.none,
      failures = Manager.Item.Failures.none,
      priority = Manager.Item.Priority.greater(one = item.priority, other = added.priority)
    )

  private def raised(item: Manager.Item, added: Manager.Item.Added): Manager.Item.Change =
    Manager.Item.Change
      .of(item)
      .modify(_.priority)
      .setTo(Manager.Item.Priority.greater(one = item.priority, other = added.priority))

  private def admitted(
      item: Manager.Item,
      expected: Manager.Item.Status,
      change: Manager.Item.Change,
      move: Manager.Item.Status.Move
  ): Either[Problems, Unit] =
    val same = item.status == expected && change.status == expected && move == Manager.Item.Status.Move.Proceed
    if same || Manager.Item.Status
        .moved(current = item.status, expected = expected, to = change.status, move = move)
        .isDefined
    then Right(())
    else refused(Refused.Raced(item.id, expected = expected, found = item.status))

  private def live(hint: Manager.Hint, item: Option[Manager.Item.Id], used: Boolean): Boolean =
    hint.retired.isEmpty && (hint.item.isEmpty || hint.item == item) &&
      (hint.standing == Manager.Hint.Standing.Standing || !used)

  final private class Implementation(transactor: Transactor, repository: Repository, goals: Goals, clock: Clock)
      extends ManagerService:
    private def now: Manager.Time = Manager.Time.at(clock)

    private def present(id: Manager.Id)(using ReadTx): Either[Problems, Manager] =
      repository.found(id).flatMap(_.fold(refused(Refused.Missing(id)))(Right(_)))

    def listed: Either[Problems, Vector[Manager]] = transactor.read(repository.listed)
    def found(id: Manager.Id): Either[Problems, Manager] = transactor.read(present(id))

    def create(created: Created)(using creator: Creator): Either[Problems, Manager] = transactor.write {
      val manager = stored(created, now, creator)
      goalKnown(goals, created.goal)
        .flatMap(_ => repository.inserted(manager))
        .flatMap(inserted => if inserted then Right(manager) else refused(Refused.Exists(created.id)))
    }

    def ensure(created: Created)(using creator: Creator): Either[Problems, Manager] = transactor.write {
      repository.found(created.id).flatMap {
        case Some(manager) => Right(manager)
        case None          =>
          goalKnown(goals, created.goal)
            .flatMap(_ => repository.inserted(stored(created, now, creator)))
            .flatMap(_ => present(created.id))
      }
    }

    def moved(
        id: Manager.Id,
        expected: Manager.State,
        to: Manager.State,
        pauseRuns: Manager.PauseRuns
    ): Either[Problems, Manager] = transactor.write {
      present(id).flatMap { manager =>
        if manager.state != expected then refused(Refused.Moved(id, expected = expected, found = manager.state))
        else
          repository.updated(
            manager.modify(_.state).setTo(to).modify(_.pauseRuns).setTo(pauseRuns).modify(_.updated).setTo(now)
          )
      }
    }

    def configured(
        id: Manager.Id,
        config: Manager.Config,
        cron: Option[Cron.Text],
        nextTick: Option[Cron.Time]
    ): Either[Problems, Manager] = transactor.write {
      present(id).flatMap(manager =>
        repository.updated(
          manager
            .modify(_.config)
            .setTo(config)
            .modify(_.cron)
            .setTo(cron)
            .modify(_.nextTick)
            .setTo(nextTick)
            .modify(_.updated)
            .setTo(now)
        )
      )
    }

    def scheduled(id: Manager.Id, nextTick: Option[Cron.Time]): Either[Problems, Manager] = transactor.write {
      present(id).flatMap(manager =>
        repository.updated(manager.modify(_.nextTick).setTo(nextTick).modify(_.updated).setTo(now))
      )
    }

    def noted(id: Manager.Id, status: Manager.StatusLine): Either[Problems, Manager] = transactor.write {
      present(id).flatMap(manager =>
        repository.updated(manager.modify(_.status).setTo(Some(status)).modify(_.updated).setTo(now))
      )
    }

    def deleted(id: Manager.Id): Either[Problems, Manager.Id] = transactor.write {
      repository.deleted(id).flatMap(gone => if gone then Right(id) else refused(Refused.Missing(id)))
    }

    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
      transactor.read(repository.items(manager, statuses))

    def itemsOf(
        managers: Set[Manager.Id],
        statuses: Set[Manager.Item.Status]
    ): Either[Problems, Vector[Manager.Item]] =
      if managers.isEmpty then Right(Vector.empty) else transactor.read(repository.itemsOf(managers, statuses))

    def unsettled: Either[Problems, Vector[Manager.Item]] = transactor.read(repository.unsettled)

    def settled(kinds: Set[ManagerKindDefinition.Item], window: SettledItems.Window): Either[Problems, SettledItems] =
      transactor.read(repository.settled(kinds, window))

    def item(id: Manager.Item.Id): Either[Problems, Manager.Item] =
      transactor.read(repository.item(id).flatMap(_.fold(refused(Refused.MissingItem(id)))(Right(_))))

    def itemFor(key: Manager.Item.Key): Either[Problems, Option[Manager.Item]] =
      transactor.read(repository.itemFor(key))

    def pace(since: Manager.Time): Either[Problems, Vector[Manager.Pace]] = transactor.read(repository.pace(since))

    def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = transactor.write {
      present(added.key.manager).flatMap(_ =>
        repository.itemFor(added.key).flatMap {
          case None                                                   => repository.insertedItem(added, now)
          case Some(item) if Manager.Item.Status.settled(item.status) =>
            repository.changed(item.id, reopened(item, added), now)
          case Some(item) => repository.changed(item.id, raised(item, added), now)
        }
      )
    }

    def transition(
        id: Manager.Item.Id,
        expected: Manager.Item.Status,
        change: Manager.Item.Change,
        move: Manager.Item.Status.Move
    ): Either[Problems, Manager.Item] = transactor.write {
      repository.lockedItem(id).flatMap {
        case None       => refused(Refused.MissingItem(id))
        case Some(item) => admitted(item, expected, change, move).flatMap(_ => repository.changed(id, change, now))
      }
    }

    def appended(event: Manager.Event.Written): Either[Problems, Manager.Event] =
      transactor.write(repository.appended(event, now))

    def events(
        manager: Manager.Id,
        before: Option[Manager.Event.Id],
        limit: Manager.Event.Limit
    ): Either[Problems, Vector[Manager.Event]] = transactor.read(repository.events(manager, before, limit))

    def pruned(before: Manager.Time): Either[Problems, Vector[Manager.Event.Id]] =
      transactor.write(repository.pruned(before))

    def hinted(hint: Manager.Hint.Written)(using creator: Creator): Either[Problems, Manager.Hint] = transactor.write {
      present(hint.manager).flatMap(_ => repository.hinted(hint, now, creator))
    }

    def retired(id: Manager.Hint.Id): Either[Problems, Manager.Hint] = transactor.write {
      repository.retired(id, now).flatMap(_.fold(refused(Refused.MissingHint(id)))(Right(_)))
    }

    def hint(id: Manager.Hint.Id): Either[Problems, Manager.Hint] =
      transactor.read(repository.hint(id)).flatMap(_.fold(refused(Refused.MissingHint(id)))(Right(_)))

    def hints(manager: Manager.Id, listed: Manager.Hint.Listed): Either[Problems, Vector[Manager.Hint]] =
      transactor.read(present(manager).flatMap(_ => repository.hints(manager, listed)))

    def effected(id: Manager.Hint.Id, effect: Manager.Hint.Effect): Either[Problems, Manager.Hint] =
      transactor.write {
        repository.effected(id, effect).flatMap(_.fold(refused(Refused.MissingHint(id)))(Right(_)))
      }

    def live(manager: Manager.Id, item: Option[Manager.Item.Id]): Either[Problems, Vector[Manager.Hint]] =
      transactor.read(repository.live(manager, item))

    def consumed(
        hints: Vector[Manager.Hint.Id],
        run: EntityId[RunJobs.Row]
    ): Either[Problems, Vector[Manager.Hint.Id]] =
      transactor.write(repository.used(hints, run))

  final class InMemory(state: SharedState[ManagerState], goals: Goals, clock: Clock) extends ManagerService:
    private def now: Manager.Time = Manager.Time.at(clock)

    private def present(id: Manager.Id): Either[Problems, Manager] =
      state.get().managers.get(id).fold(refused(Refused.Missing(id)))(Right(_))

    private def put(manager: Manager): Either[Problems, Manager] =
      val _ = state.updateAndGet(current => current.modify(_.managers).using(_.updated(manager.id, manager)))
      Right(manager)

    private def putItem(item: Manager.Item): Either[Problems, Manager.Item] =
      val _ = state.updateAndGet(current => current.modify(_.items).using(_.updated(item.id, item)))
      Right(item)

    private def applied(item: Manager.Item, change: Manager.Item.Change): Manager.Item =
      item
        .modify(_.status)
        .setTo(change.status)
        .modify(_.run)
        .setTo(change.run)
        .modify(_.evaluated)
        .setTo(change.evaluated)
        .modify(_.notBefore)
        .setTo(change.notBefore)
        .modify(_.hold)
        .setTo(change.hold)
        .modify(_.state)
        .setTo(change.state)
        .modify(_.outcome)
        .setTo(change.outcome)
        .modify(_.attempts)
        .setTo(change.attempts)
        .modify(_.failures)
        .setTo(change.failures)
        .modify(_.priority)
        .setTo(change.priority)
        .modify(_.updated)
        .setTo(now)

    def listed: Either[Problems, Vector[Manager]] =
      Right(state.get().managers.values.toVector.sortBy(_.id)(using Manager.Id.collated))

    def found(id: Manager.Id): Either[Problems, Manager] = present(id)

    def create(created: Created)(using creator: Creator): Either[Problems, Manager] = state.atomically {
      goalKnown(goals, created.goal).flatMap(_ =>
        if state.get().managers.contains(created.id) then refused(Refused.Exists(created.id))
        else put(stored(created, now, creator))
      )
    }

    def ensure(created: Created)(using creator: Creator): Either[Problems, Manager] = state.atomically {
      state
        .get()
        .managers
        .get(created.id)
        .fold(goalKnown(goals, created.goal).flatMap(_ => put(stored(created, now, creator))))(Right(_))
    }

    def moved(
        id: Manager.Id,
        expected: Manager.State,
        to: Manager.State,
        pauseRuns: Manager.PauseRuns
    ): Either[Problems, Manager] = state.atomically {
      present(id).flatMap { manager =>
        if manager.state != expected then refused(Refused.Moved(id, expected = expected, found = manager.state))
        else put(manager.modify(_.state).setTo(to).modify(_.pauseRuns).setTo(pauseRuns).modify(_.updated).setTo(now))
      }
    }

    def configured(
        id: Manager.Id,
        config: Manager.Config,
        cron: Option[Cron.Text],
        nextTick: Option[Cron.Time]
    ): Either[Problems, Manager] = state.atomically {
      present(id).flatMap(manager =>
        put(
          manager
            .modify(_.config)
            .setTo(config)
            .modify(_.cron)
            .setTo(cron)
            .modify(_.nextTick)
            .setTo(nextTick)
            .modify(_.updated)
            .setTo(now)
        )
      )
    }

    def scheduled(id: Manager.Id, nextTick: Option[Cron.Time]): Either[Problems, Manager] = state.atomically {
      present(id).flatMap(manager => put(manager.modify(_.nextTick).setTo(nextTick).modify(_.updated).setTo(now)))
    }

    def noted(id: Manager.Id, status: Manager.StatusLine): Either[Problems, Manager] = state.atomically {
      present(id).flatMap(manager => put(manager.modify(_.status).setTo(Some(status)).modify(_.updated).setTo(now)))
    }

    def deleted(id: Manager.Id): Either[Problems, Manager.Id] = state.atomically {
      present(id).map { _ =>
        val _ = state.updateAndGet { current =>
          val hints = current.hints.filter((_, hint) => hint.manager == id).keySet
          current
            .modify(_.managers)
            .using(_ - id)
            .modify(_.items)
            .using(_.filterNot((_, item) => item.manager == id))
            .modify(_.events)
            .using(_.filterNot(_.manager == id))
            .modify(_.hints)
            .using(_ -- hints)
            .modify(_.uses)
            .using(_.filterNot((hint, _) => hints.contains(hint)))
        }
        id
      }
    }

    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
      Right(
        state
          .get()
          .items
          .values
          .filter(item => item.manager == manager && (statuses.isEmpty || statuses.contains(item.status)))
          .toVector
          .sorted(using Manager.Item.listed)
      )

    def itemsOf(
        managers: Set[Manager.Id],
        statuses: Set[Manager.Item.Status]
    ): Either[Problems, Vector[Manager.Item]] =
      managers.toVector
        .sorted(using Manager.Id.collated)
        .foldLeft[Either[Problems, Vector[Manager.Item]]](Right(Vector.empty))((done, manager) =>
          for kept <- done; found <- items(manager, statuses) yield kept ++ found
        )

    def unsettled: Either[Problems, Vector[Manager.Item]] =
      Right(
        state
          .get()
          .items
          .values
          .filterNot(item => Manager.Item.Status.settled(item.status))
          .toVector
          .sorted(using
            Ordering.by[Manager.Item, Manager.Id](_.manager)(using Manager.Id.collated).orElse(Manager.Item.listed)
          )
      )

    def settled(kinds: Set[ManagerKindDefinition.Item], window: SettledItems.Window): Either[Problems, SettledItems] =
      val current = state.get()
      Right(SettledItems.summarized(current.managers.values.toVector, current.items.values.toVector, kinds, window))

    def item(id: Manager.Item.Id): Either[Problems, Manager.Item] =
      state.get().items.get(id).fold(refused(Refused.MissingItem(id)))(Right(_))

    def itemFor(key: Manager.Item.Key): Either[Problems, Option[Manager.Item]] =
      Right(state.get().items.values.find(item => Manager.Item.Key(item.manager, item.kind, item.target) == key))

    def pace(since: Manager.Time): Either[Problems, Vector[Manager.Pace]] =
      val items = state.get().items.values.toVector
      Right(
        items
          .map(_.manager)
          .distinct
          .sorted(using Manager.Id.collated)
          .map(manager => Manager.Pace.of(manager, items.filter(_.manager == manager), since))
      )

    def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = state.atomically {
      present(added.key.manager).flatMap(_ =>
        itemFor(added.key).flatMap {
          case None =>
            val at = now
            val id = state.get().nextItem
            val _ = state.updateAndGet(_.modify(_.nextItem).using(Manager.Item.Id.next))
            putItem(
              Manager.Item(
                id = id,
                manager = added.key.manager,
                kind = added.key.kind,
                target = added.key.target,
                status = Manager.Item.Status.Pending,
                priority = added.priority,
                attempts = Manager.Item.Attempts.none,
                failures = Manager.Item.Failures.none,
                run = None,
                evaluated = None,
                notBefore = added.notBefore,
                hold = None,
                state = added.state,
                outcome = None,
                origin = added.origin,
                created = at,
                updated = at
              )
            )
          case Some(item) if Manager.Item.Status.settled(item.status) => putItem(applied(item, reopened(item, added)))
          case Some(item)                                             => putItem(applied(item, raised(item, added)))
        }
      )
    }

    def transition(
        id: Manager.Item.Id,
        expected: Manager.Item.Status,
        change: Manager.Item.Change,
        move: Manager.Item.Status.Move
    ): Either[Problems, Manager.Item] = state.atomically {
      item(id).flatMap(found => admitted(found, expected, change, move).flatMap(_ => putItem(applied(found, change))))
    }

    def appended(event: Manager.Event.Written): Either[Problems, Manager.Event] = state.atomically {
      val id = state.get().nextEvent
      val written = Manager.Event(id, event.manager, event.item, event.run, now, event.kind, event.text)
      val _ = state.updateAndGet(
        _.modify(_.nextEvent).using(Manager.Event.Id.next).modify(_.events).using(_ :+ written)
      )
      Right(written)
    }

    def events(
        manager: Manager.Id,
        before: Option[Manager.Event.Id],
        limit: Manager.Event.Limit
    ): Either[Problems, Vector[Manager.Event]] =
      Right(
        state
          .get()
          .events
          .filter(event =>
            event.manager == manager && before.forall(last => ManagerService.earlier(id = event.id, than = last))
          )
          .sortBy(_.id)(using summon[Ordering[Manager.Event.Id]].reverse)
          .take(Manager.Event.Limit.count(limit))
      )

    def pruned(before: Manager.Time): Either[Problems, Vector[Manager.Event.Id]] = state.atomically {
      val gone = state.get().events.filter(event => ManagerService.older(at = event.at, than = before))
      val _ = state.updateAndGet(_.modify(_.events).using(_.filterNot(event => gone.contains(event))))
      Right(gone.map(_.id).sorted)
    }

    def hinted(hint: Manager.Hint.Written)(using creator: Creator): Either[Problems, Manager.Hint] = state.atomically {
      present(hint.manager).map { _ =>
        val id = state.get().nextHint
        val written = Manager.Hint(
          id = id,
          manager = hint.manager,
          item = hint.item,
          text = hint.text,
          effect = hint.effect,
          author = hint.author,
          standing = hint.standing,
          created = now,
          retired = None,
          creator = creator
        )
        val _ = state.updateAndGet(
          _.modify(_.nextHint).using(Manager.Hint.Id.next).modify(_.hints).using(_.updated(id, written))
        )
        written
      }
    }

    def retired(id: Manager.Hint.Id): Either[Problems, Manager.Hint] = state.atomically {
      state.get().hints.get(id).fold(refused(Refused.MissingHint(id))) { hint =>
        val gone = hint.modify(_.retired).using(_.orElse(Some(now)))
        val _ = state.updateAndGet(_.modify(_.hints).using(_.updated(id, gone)))
        Right(gone)
      }
    }

    def hint(id: Manager.Hint.Id): Either[Problems, Manager.Hint] =
      state.get().hints.get(id).fold(refused(Refused.MissingHint(id)))(Right(_))

    def hints(manager: Manager.Id, listed: Manager.Hint.Listed): Either[Problems, Vector[Manager.Hint]] =
      present(manager).map(_ =>
        state
          .get()
          .hints
          .values
          .filter(hint => hint.manager == manager && (listed == Manager.Hint.Listed.Every || hint.retired.isEmpty))
          .toVector
          .sortBy(_.id)
      )

    def effected(id: Manager.Hint.Id, effect: Manager.Hint.Effect): Either[Problems, Manager.Hint] = state.atomically {
      state.get().hints.get(id).fold(refused(Refused.MissingHint(id))) { hint =>
        val written = hint.modify(_.effect).setTo(Some(effect))
        val _ = state.updateAndGet(_.modify(_.hints).using(_.updated(id, written)))
        Right(written)
      }
    }

    def live(manager: Manager.Id, item: Option[Manager.Item.Id]): Either[Problems, Vector[Manager.Hint]] =
      val current = state.get()
      Right(
        current.hints.values
          .filter(hint =>
            hint.manager == manager &&
              ManagerService.live(hint, item, used = current.uses.exists((used, _) => used == hint.id))
          )
          .toVector
          .sortBy(_.id)
      )

    def consumed(
        hints: Vector[Manager.Hint.Id],
        run: EntityId[RunJobs.Row]
    ): Either[Problems, Vector[Manager.Hint.Id]] =
      state.atomically {
        val fresh = hints.distinct.filter(hint => !state.get().uses.contains((hint, run)))
        val _ = state.updateAndGet(_.modify(_.uses).using(_ ++ fresh.map(_ -> run)))
        Right(fresh)
      }

  private def earlier(id: Manager.Event.Id, than: Manager.Event.Id): Boolean =
    summon[Ordering[Manager.Event.Id]].lt(id, than)

  private def older(at: Manager.Time, than: Manager.Time): Boolean = summon[Ordering[Manager.Time]].lt(at, than)
