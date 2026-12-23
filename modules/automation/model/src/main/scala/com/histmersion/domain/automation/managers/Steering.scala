package com.histmersion
package domain.automation.managers

import domain.automation.agents.Engine
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedTransactor
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}

final class Steering(
    managers: ManagerService,
    kinds: Vector[ManagerKindDefinition],
    runs: Steering.Runs,
    approvals: Supervisor.Approvals,
    transaction: SharedTransactor,
    clock: Clock
):
  private def now: Manager.Time = Manager.Time.at(clock)

  private object Site extends ManagerKindDefinition.Site:
    def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = managers.add(added)
    def chain(into: Manager.Id, added: Manager.Item.Added): Either[Problems, Manager.Item] =
      managers.add(added.modify(_.key.manager).setTo(into))
    def event(written: Manager.Event.Written): Either[Problems, Manager.Event] = managers.appended(written)
    def approval(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] = approvals.decided(id)
    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
      managers.items(manager, statuses)
    def standing(manager: Manager.Id): Either[Problems, Vector[Manager.Hint]] =
      managers.hints(manager, Manager.Hint.Listed.Live)
    def now: Manager.Time = Steering.this.now

  def kindOf(manager: Manager): Either[Problems, ManagerKindDefinition] =
    kinds.find(_.kind == manager.kind).toRight(NonEmptyVector.one(Steering.Refused.UnknownKind(manager.kind)))

  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
    kinds.foldLeft(Vector.empty[ManagerKindDefinition.Mark])((found, kind) =>
      if kind.items.exists(_.name == item.kind) then found ++ kind.marks(item) else found
    )

  def effective(manager: Manager): Manager.Config =
    kinds
      .find(_.kind == manager.kind)
      .fold(manager.config)(kind => Manager.Config.merged(base = kind.defaults, over = manager.config))

  def works(manager: Manager): Vector[ManagerKindDefinition.ItemKind] =
    kinds.find(_.kind == manager.kind).fold(Vector.empty)(_.items)

  def create(asked: Steering.Create)(using Creator): Either[Problems, Manager] =
    for
      kind <- kinds
        .find(_.kind == asked.kind)
        .toRight(NonEmptyVector.one(Steering.Refused.UnknownKind(asked.kind)))
      id <- Steering.identity(kind.kind, asked.goal)
      config <- settled(kind, asked.settings)
      cron <- timed(asked.cron.orElse(kind.cron), asked.least)
      made <- transaction.atomically {
        for
          made <- managers.create(
            ManagerService.Created(
              id = id,
              kind = kind.kind,
              goal = asked.goal,
              state = asked.state,
              pauseRuns = Manager.PauseRuns(literal = false),
              config = config,
              cron = cron.map(_._1),
              nextTick = cron.flatMap(_._2)
            )
          )
          _ <- managers.appended(
            Manager.Event.Written(made.id, None, None, Manager.Event.Kind.Paused, Steering.Words.created(made))
          )
        yield made
      }
    yield made

  def update(id: Manager.Id, asked: Steering.Update): Either[Problems, Manager] =
    for
      manager <- managers.found(id)
      kind <- kindOf(manager)
      config <- asked.settings.fold[Either[Problems, Manager.Config]](Right(manager.config))(settled(kind, _))
      cron <- asked.cron match
        case None                                => Right(manager.cron.map(text => (text, manager.nextTick)))
        case Some(text) if Cron.Text.blank(text) => Right(None)
        case Some(text)                          => timed(Some(text), asked.least)
      written <- transaction.atomically {
        for
          written <- managers.configured(manager.id, config, cron.map(_._1), cron.flatMap(_._2))
          _ <- managers.appended(
            Manager.Event.Written(manager.id, None, None, Manager.Event.Kind.Evaluated, Steering.Words.updated)
          )
        yield written
      }
    yield written

  def delete(id: Manager.Id)(using Creator): Either[Problems, Manager.Id] =
    for
      manager <- managers.found(id)
      running <- managers.items(manager.id, Set(Manager.Item.Status.Active))
      _ <- controlled(running, Engine.Action.Cancel)
      gone <- managers.deleted(manager.id)
    yield gone

  def act(id: Manager.Id, action: Steering.Action, withRuns: Manager.PauseRuns)(using
      Creator
  ): Either[Problems, Manager] =
    for
      manager <- managers.found(id)
      open <- managers.items(manager.id, Steering.open)
      moved <- transaction.atomically {
        for
          moved <- action match
            case Steering.Action.Pause =>
              managers.moved(manager.id, expected = manager.state, to = Manager.State.Paused, pauseRuns = withRuns)
            case Steering.Action.Resume =>
              managers.moved(
                manager.id,
                expected = manager.state,
                to = Manager.State.Active,
                pauseRuns = Manager.PauseRuns(literal = false)
              )
            case Steering.Action.Stop =>
              managers
                .moved(
                  manager.id,
                  expected = manager.state,
                  to = Manager.State.Stopped,
                  pauseRuns = Manager.PauseRuns(literal = false)
                )
                .flatMap(stopped => Steering.all(open)(item => cancelled(item)).map(_ => stopped))
          _ <- managers.appended(
            Manager.Event.Written(manager.id, None, None, Manager.Event.Kind.Paused, Steering.Words.acted(action))
          )
        yield moved
      }
      running = open.filter(_.status == Manager.Item.Status.Active)
      _ <- action match
        case Steering.Action.Pause if Steering.Flag.on(withRuns)           => controlled(running, Engine.Action.Pause)
        case Steering.Action.Pause                                         => Right(())
        case Steering.Action.Resume if Steering.Flag.on(manager.pauseRuns) =>
          controlled(running, Engine.Action.Resume)
        case Steering.Action.Resume => Right(())
        case Steering.Action.Stop   => controlled(running, Engine.Action.Cancel)
    yield moved

  def page(
      id: Manager.Id,
      statuses: Set[Manager.Item.Status],
      from: Steering.Count,
      size: Steering.Count
  ): Either[Problems, Steering.Page] =
    for
      manager <- managers.found(id)
      items <- managers.items(manager.id, statuses)
    yield
      val listed = items.sorted(using Manager.Item.listed)
      Steering.Page(
        items = listed.slice(Steering.Count.number(from), Steering.Count.number(from) + Steering.Count.number(size)),
        total = Steering.Count.of(listed.size)
      )

  def summary(manager: Manager): Either[Problems, Steering.Summary] =
    for
      items <- managers.items(manager.id, Set.empty)
      last <- managers.events(manager.id, None, Manager.Event.Limit(1))
    yield Steering.Summary.of(items, works(manager), last.headOption)

  def add(id: Manager.Id, asked: Steering.Add): Either[Problems, Steering.Added] =
    for
      manager <- managers.found(id)
      kind <- kindOf(manager)
      added <- adding(manager, kind, asked)
    yield added

  def enqueue(asked: Steering.Enqueue): Either[Problems, Steering.Added] =
    for
      kind <- kinds
        .find(_.items.exists(_.name == asked.item))
        .toRight(NonEmptyVector.one(Steering.Refused.UnknownItem(asked.item)))
      goal = asked.goal.orElse(
        Option
          .when(!Supervisor.libraryWide.contains(kind.kind))(asked.targets.headOption)
          .flatten
          .map(target => Goal.Slug.lift.carried(target))
      )
      id <- Steering.identity(kind.kind, goal)
      manager <- managers.found(id)
      added <- adding(manager, kind, Steering.Add(asked.item, asked.targets, asked.priority))
    yield added

  def patch(id: Manager.Id, item: Manager.Item.Id, patch: Steering.Patch)(using
      Creator
  ): Either[Problems, Manager.Item] =
    for
      manager <- managers.found(id)
      found <- managers.item(item)
      _ <-
        if found.manager == manager.id then Right(())
        else Left(NonEmptyVector.one(Steering.Refused.Elsewhere(found.id, manager.id)))
      _ <- patch match
        case Steering.Patch.Hold(Some(until), _, _) if !Manager.Item.Hold.Until.readable(until) =>
          Left(NonEmptyVector.one(Steering.Refused.Until(until)))
        case Steering.Patch.Hold(_, _, _) | Steering.Patch.Release | Steering.Patch.Skip(_) | Steering.Patch.Reopen |
            Steering.Patch.Prioritise(_) =>
          Right(())
      written <- transaction.atomically {
        for
          written <- managers.transition(found.id, found.status, Steering.changed(found, patch), move(patch))
          _ <- managers.appended(
            Manager.Event.Written(
              manager.id,
              Some(found.id),
              None,
              Steering.kindOf(patch),
              Steering.Words.patched(written, patch)
            )
          )
        yield written
      }
      _ <- (patch, found.status) match
        case (Steering.Patch.Skip(_), Manager.Item.Status.Active) => controlled(Vector(found), Engine.Action.Cancel)
        case _                                                    => Right(())
    yield written

  private def move(patch: Steering.Patch): Manager.Item.Status.Move = patch match
    case Steering.Patch.Reopen => Manager.Item.Status.Move.Reopen
    case Steering.Patch.Hold(_, _, _) | Steering.Patch.Release | Steering.Patch.Skip(_) |
        Steering.Patch.Prioritise(_) =>
      Manager.Item.Status.Move.Proceed

  private def adding(
      manager: Manager,
      kind: ManagerKindDefinition,
      asked: Steering.Add
  ): Either[Problems, Steering.Added] =
    for
      _ <-
        if kind.items.exists(_.name == asked.item) then Right(())
        else Left(NonEmptyVector.one(Steering.Refused.Foreign(asked.item, kind.kind)))
      targets <- Steering.all(asked.targets)(target => kind.target(asked.item, target))
      expansion <- kind.expand(manager, asked.item, targets, Site)
      priority = asked.priority.getOrElse(Manager.Item.Priority.person)
      wanted = (
        if expansion.added.isEmpty && expansion.skipped.isEmpty then
          targets.map(target =>
            Manager.Item.Added(
              Manager.Item.Key(manager.id, asked.item, target),
              priority,
              None,
              Manager.Item.State.empty,
              Manager.Item.Origin.Person
            )
          )
        else expansion.added
      ).map(added =>
        added.modify(_.priority).using(found => Manager.Item.Priority.greater(one = found, other = priority))
      )
      written <- transaction.atomically {
        Steering.all(wanted) { added =>
          for
            item <- managers.add(added)
            _ <- kind.added(manager, item, Site)
            _ <- managers.appended(
              Manager.Event.Written(
                manager.id,
                Some(item.id),
                None,
                Manager.Event.Kind.Evaluated,
                Steering.Words.enqueued(item)
              )
            )
          yield item
        }
      }
    yield Steering.Added(manager.id, written, expansion.skipped)

  private def settled(
      kind: ManagerKindDefinition,
      specs: Vector[Manager.Config.Spec]
  ): Either[Problems, Manager.Config] =
    Manager.Config.parsed(specs).flatMap { config =>
      val foreign = Manager.Config.keys(config).filterNot(kind.settingsKeys.contains)
      if foreign.isEmpty then Right(config)
      else Left(NonEmptyVector.one(Steering.Refused.Settings(kind.kind, keys = foreign, known = kind.settingsKeys)))
    }

  private def timed(
      text: Option[Cron.Text],
      least: Duration
  ): Either[Problems, Option[(Cron.Text, Option[Cron.Time])]] =
    text.filterNot(Cron.Text.blank) match
      case None        => Right(None)
      case Some(found) =>
        val at = Manager.Time.firing(now)
        Cron.checked(found, at, least).map(cron => Some(found -> cron.next(at)))

  private def cancelled(item: Manager.Item): Either[Problems, Manager.Item] =
    managers.transition(
      item.id,
      item.status,
      Manager.Item.Change
        .of(item)
        .modify(_.status)
        .setTo(Manager.Item.Status.Cancelled)
        .modify(_.outcome)
        .setTo(Some(Steering.Words.stopped)),
      Manager.Item.Status.Move.Proceed
    )

  private def controlled(items: Vector[Manager.Item], action: Engine.Action)(using Creator): Either[Problems, Unit] =
    Steering
      .all(items.flatMap(_.run))(run =>
        runs.controlled(run, action) match
          case Left(problems) if problems.toVector.forall(_.outcome == Outcome.Conflict) => Right(())
          case other                                                                     => other
      )
      .map(_ => ())

object Steering:
  trait Runs:
    def controlled(run: EntityId[RunJobs.Row], action: Engine.Action)(using Creator): Either[Problems, Unit]

  object Runs:
    def none: Runs = new Runs:
      def controlled(run: EntityId[RunJobs.Row], action: Engine.Action)(using Creator): Either[Problems, Unit] =
        Left(NonEmptyVector.one(Refused.NoRuns))

  final case class Create(
      kind: ManagerKindDefinition.Kind,
      goal: Option[Goal.Slug],
      settings: Vector[Manager.Config.Spec],
      state: Manager.State,
      cron: Option[Cron.Text],
      least: Duration
  ) derives CanEqual

  final case class Update(settings: Option[Vector[Manager.Config.Spec]], cron: Option[Cron.Text], least: Duration)
      derives CanEqual

  enum Action derives CanEqual:
    case Pause, Resume, Stop

  final case class Add(
      item: ManagerKindDefinition.Item,
      targets: Vector[Manager.Item.Target],
      priority: Option[Manager.Item.Priority]
  ) derives CanEqual

  final case class Enqueue(
      item: ManagerKindDefinition.Item,
      targets: Vector[Manager.Item.Target],
      goal: Option[Goal.Slug],
      priority: Option[Manager.Item.Priority]
  ) derives CanEqual

  final case class Added(
      manager: Manager.Id,
      items: Vector[Manager.Item],
      skipped: Vector[ManagerKindDefinition.Skipped]
  ) derives CanEqual

  enum Patch derives CanEqual:
    case Hold(
        until: Option[Manager.Item.Hold.Until],
        untilSource: Option[Manager.Item.Hold.Source],
        reason: Option[Manager.Item.Hold.Reason]
    )
    case Release
    case Skip(reason: Option[Manager.Item.Hold.Reason])
    case Reopen
    case Prioritise(priority: Manager.Item.Priority)

  final case class Page(items: Vector[Manager.Item], total: Count) derives CanEqual

  final case class Tally(status: Manager.Item.Status, count: Count) derives CanEqual

  final case class KindTally(
      kind: ManagerKindDefinition.Item,
      work: Work,
      tallies: Vector[Tally],
      total: Count
  ) derives CanEqual

  enum Work derives CanEqual:
    case Run, Runless, Unknown

  final case class Summary(
      byStatus: Vector[Tally],
      byKind: Vector[KindTally],
      total: Count,
      inFlight: Count,
      last: Option[Manager.Event]
  ) derives CanEqual

  object Summary:
    def of(
        items: Vector[Manager.Item],
        works: Vector[ManagerKindDefinition.ItemKind],
        last: Option[Manager.Event]
    ): Summary =
      def tallies(of: Vector[Manager.Item]): Vector[Tally] =
        Manager.Item.Status.values.toVector.map(status => Tally(status, Count.of(of.count(_.status == status))))
      val declared = works.map(_.name)
      val kinds = declared ++ items.map(_.kind).distinct.filterNot(declared.contains).sortBy(Words.item)
      Summary(
        byStatus = tallies(items),
        byKind = kinds.map(kind =>
          val own = items.filter(_.kind == kind)
          KindTally(
            kind = kind,
            work = works
              .find(_.name == kind)
              .fold(Work.Unknown)(found =>
                found.work match
                  case ManagerKindDefinition.Work.Pipeline(_) => Work.Run
                  case ManagerKindDefinition.Work.Runless     => Work.Runless
              ),
            tallies = tallies(own),
            total = Count.of(own.size)
          )
        ),
        total = Count.of(items.size),
        inFlight = Count.of(items.count(item => item.status == Manager.Item.Status.Active && item.run.nonEmpty)),
        last = last
      )

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[managers] def of(count: Int): Count = carry(count.max(0))
    private[managers] def number(count: Count): Int = unwrap(count)
    def first: Count = Count(0)

  enum Refused extends Problem derives CanEqual:
    case UnknownKind(kind: ManagerKindDefinition.Kind)
    case UnknownItem(item: ManagerKindDefinition.Item)
    case Foreign(item: ManagerKindDefinition.Item, kind: ManagerKindDefinition.Kind)
    case NeedsGoal(kind: ManagerKindDefinition.Kind)
    case LibraryWide(kind: ManagerKindDefinition.Kind)
    case Settings(
        kind: ManagerKindDefinition.Kind,
        keys: Vector[ManagerKindDefinition.SettingKey],
        known: Vector[ManagerKindDefinition.SettingKey]
    )
    case Elsewhere(item: Manager.Item.Id, manager: Manager.Id)
    case Until(until: Manager.Item.Hold.Until)
    case NoRuns

    def outcome: Outcome = this match
      case UnknownKind(_) | UnknownItem(_) | Foreign(_, _) | NeedsGoal(_) | LibraryWide(_) | Settings(_, _, _) |
          Until(_) =>
        Outcome.Usage
      case Elsewhere(_, _) => Outcome.NotFound
      case NoRuns          => Outcome.Unavailable

  def open: Set[Manager.Item.Status] =
    Set(Manager.Item.Status.Pending, Manager.Item.Status.Held, Manager.Item.Status.Active)

  def identity(kind: ManagerKindDefinition.Kind, goal: Option[Goal.Slug]): Either[Problems, Manager.Id] =
    (Supervisor.libraryWide.contains(kind), goal) match
      case (true, None)        => Right(Manager.Id.lift.rewrapped(kind))
      case (true, Some(_))     => Left(NonEmptyVector.one(Refused.LibraryWide(kind)))
      case (false, None)       => Left(NonEmptyVector.one(Refused.NeedsGoal(kind)))
      case (false, Some(slug)) => Right(Words.scoped(kind, slug))

  private def kindOf(patch: Patch): Manager.Event.Kind = patch match
    case Patch.Hold(_, _, _)                                => Manager.Event.Kind.Held
    case Patch.Skip(_)                                      => Manager.Event.Kind.Stopped
    case Patch.Release | Patch.Reopen | Patch.Prioritise(_) => Manager.Event.Kind.Evaluated

  private def changed(item: Manager.Item, patch: Patch): Manager.Item.Change =
    val kept = Manager.Item.Change.of(item)
    patch match
      case Patch.Hold(until, untilSource, reason) =>
        kept
          .modify(_.status)
          .setTo(Manager.Item.Status.Held)
          .modify(_.hold)
          .setTo(
            Some(
              Manager.Item.Hold(
                until = until,
                untilSource = untilSource,
                reason = reason.getOrElse(Words.heldByPerson),
                hint = None,
                untilApproval = None,
                focus = None
              )
            )
          )
      case Patch.Release =>
        kept
          .modify(_.status)
          .setTo(Manager.Item.Status.Pending)
          .modify(_.hold)
          .setTo(None)
          .modify(_.notBefore)
          .setTo(None)
      case Patch.Skip(reason) =>
        kept
          .modify(_.status)
          .setTo(Manager.Item.Status.Stopped)
          .modify(_.hold)
          .setTo(None)
          .modify(_.outcome)
          .setTo(Some(Words.skipped(reason)))
      case Patch.Reopen =>
        kept
          .modify(_.status)
          .setTo(Manager.Item.Status.Pending)
          .modify(_.attempts)
          .setTo(Manager.Item.Attempts.none)
          .modify(_.failures)
          .setTo(Manager.Item.Failures.none)
          .modify(_.run)
          .setTo(None)
          .modify(_.notBefore)
          .setTo(None)
          .modify(_.hold)
          .setTo(None)
          .modify(_.outcome)
          .setTo(None)
      case Patch.Prioritise(priority) => kept.modify(_.priority).setTo(priority)

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for
        kept <- done
        next <- step(value)
      yield kept :+ next
    )

  private object Flag extends Newtype[Boolean, Pure]:
    private[Steering] def on(flag: Manager.PauseRuns): Boolean = unwrap(lift.carried(flag))

  private object Words extends Newtype[String, Pure]:
    private[Steering] def item(kind: ManagerKindDefinition.Item): String = text(kind)
    private[Steering] def scoped(kind: ManagerKindDefinition.Kind, goal: Goal.Slug): Manager.Id =
      Manager.Id.lift.carried(carry(s"${text(kind)}:${text(goal).trim}"))
    private[Steering] def created(manager: Manager): Manager.Event.Text =
      event(
        s"created ${text(manager.state.wire)}" + manager.cron.fold("")(cron => s", cron `${text(cron)}`")
      )
    private[Steering] def updated: Manager.Event.Text = event("settings and cron updated by a person")
    private[Steering] def acted(action: Action): Manager.Event.Text = event(action match
      case Action.Pause  => "paused by a person"
      case Action.Resume => "resumed by a person"
      case Action.Stop   => "stopped by a person: its open items cancelled")
    private[Steering] def enqueued(item: Manager.Item): Manager.Event.Text =
      event(s"${text(item.target)} enqueued by a ${text(item.origin.wire)} (priority ${number(item.priority)})")
    private[Steering] def patched(item: Manager.Item, patch: Patch): Manager.Event.Text =
      val target = text(item.target)
      event(patch match
        case Patch.Hold(_, _, _)        => s"$target held by a person"
        case Patch.Release              => s"$target released by a person"
        case Patch.Skip(_)              => s"$target skipped by a person"
        case Patch.Reopen               => s"$target reopened by a person"
        case Patch.Prioritise(priority) => s"$target given priority ${number(priority)} by a person")
    private[Steering] def heldByPerson: Manager.Item.Hold.Reason =
      Manager.Item.Hold.Reason.lift.carried(carry("held by a person"))
    private[Steering] def skipped(reason: Option[Manager.Item.Hold.Reason]): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry("skipped by a person" + reason.fold("")(found => s": ${text(found)}")))
    private[Steering] def stopped: Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry("cancelled: its manager was stopped"))
    private def event(raw: String): Manager.Event.Text = Manager.Event.Text.lift.carried(carry(raw))
    private def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))
    private def number(priority: Manager.Item.Priority): Int = Numbers.of(priority)

  private object Numbers extends Newtype[Int, Pure]:
    private[Steering] def of(priority: Manager.Item.Priority): Int = unwrap(lift.carried(priority))
