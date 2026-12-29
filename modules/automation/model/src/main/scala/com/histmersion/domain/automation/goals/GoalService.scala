package com.histmersion
package domain.automation.goals

import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.{IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

trait GoalService:
  def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], Goal.Slug]]
  def snapshot: Either[Problems, GoalService.State]
  def tally: Either[Problems, GoalService.Tally]
  def known(slug: Goal.Slug): Either[Problems, Boolean]
  def canonical(slug: Goal.Slug): Either[Problems, Goal.Slug]
  def queueLinks(slug: Goal.Slug): Either[Problems, Vector[QueueItem.Text]]
  def worklist(items: Vector[QueueItem]): Either[Problems, GoalService.Worklist]
  def put(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit]
  def imported(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit]
  def rename(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)(using Creator): Either[Problems, Unit]
  def alias(value: StoredGoal.Alias)(using Creator): Either[Problems, Unit]
  def delete(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit]

object GoalService:
  final case class Label(slug: Goal.Slug, title: Goal.Title)
  final case class ItemLink(ref: QueueItem.Text, goal: Label)
  final case class Worklist(labels: Vector[Label], links: Vector[ItemLink])

  object Worklist:
    def of(state: State, refs: Vector[QueueItem.Text], slugs: Vector[Goal.Slug]): Worklist =
      val labels = slugs.distinct
        .sorted(using Goal.Slug.listed)
        .flatMap(slug => State.located(state, slug).map(goal => Label(slug, goal.goal.title)))
      val selected = refs.toSet
      val links = State
        .listed(state, None)
        .flatMap(goal =>
          goal.links.collect {
            case link if link.kind == Goal.Link.Kind.QueueItem && selected(QueueItem.Text.lift.carried(link.ref)) =>
              ItemLink(QueueItem.Text.lift.carried(link.ref), Label(goal.goal.slug, goal.goal.title))
          }
        )
      Worklist(labels, ordered(links))

    def ordered(links: Vector[ItemLink]): Vector[ItemLink] =
      links.sortBy(link => (Goal.Slug.lift.carried(link.ref), Goal.Slug.lift.carried(link.goal.title), link.goal.slug))(
        using Ordering.Tuple3(using Goal.Slug.listed, Goal.Slug.listed, Goal.Slug.listed)
      )

  private enum Provenance:
    case Local, Carried
  final case class Tally(goals: Tally.Goals, latest: Option[Bundle.Time]) derives CanEqual

  object Tally:
    type Goals = Goals.T
    object Goals extends Newtype[Int, Pure]:
      private[goals] def counted(goals: Int): Goals = carry(goals)

    def of(goals: Vector[StoredGoal]): Tally =
      Tally(goals = Goals.counted(goals.size), latest = goals.map(_.mark.updated).maxOption)

  final case class State(goals: Vector[StoredGoal], aliases: Vector[StoredGoal.Alias])
  object State:
    def empty: State = State(Vector.empty, Vector.empty)
    def canonical(state: State, slug: Goal.Slug): Goal.Slug = state.aliases
      .find(_.alias == slug)
      .flatMap(alias => state.goals.find(_.mark.uid == alias.goalUid))
      .fold(slug)(_.goal.slug)
    def located(state: State, slug: Goal.Slug): Option[StoredGoal] =
      val current = canonical(state, slug)
      state.goals.find(_.goal.slug == current)

    def parent(state: State, goal: StoredGoal): Option[Goal.Slug] =
      goal.parentUid.flatMap(uid => state.goals.find(_.mark.uid == uid)).map(_.goal.slug)

    def children(state: State, goal: StoredGoal): Vector[StoredGoal] =
      state.goals.filter(_.parentUid.contains(goal.mark.uid)).sortBy(_.goal.slug)(using Goal.Slug.listed)

    def listed(state: State, status: Option[Goal.Status]): Vector[StoredGoal] =
      state.goals.filter(goal => status.forall(_ == goal.goal.status)).sortBy(_.goal.slug)(using Goal.Slug.listed)

    def ordered(value: State): State = State(
      value.goals.map(StoredGoal.ordered).sortWith((a, b) => a.mark.uid.precedes(b.mark.uid)),
      value.aliases.sortBy(_.alias)(using Goal.Slug.listed)
    )

  enum Refused extends Problem derives CanEqual:
    case Concurrent, Taken, Missing
    def outcome: Outcome = this match
      case Concurrent | Taken => Outcome.Conflict
      case Missing            => Outcome.NotFound

  private def refused(value: Refused): Either[Problems, Unit] = Left(NonEmptyVector.one(value))

  trait Repository:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Goal.Slug]]
    def queueLinks(slug: Goal.Slug)(using ReadTx): Either[Problems, Vector[QueueItem.Text]]
    def worklist(refs: Vector[QueueItem.Text], slugs: Vector[Goal.Slug])(using ReadTx): Either[Problems, Worklist]
    def snapshot(using ReadTx): Either[Problems, State]
    def tally(using ReadTx): Either[Problems, Tally]
    def known(slug: Goal.Slug)(using ReadTx): Either[Problems, Boolean]
    def put(value: StoredGoal, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit]
    def carried(value: StoredGoal, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit]
    def rename(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
    def alias(value: StoredGoal.Alias)(using WriteTx): Either[Problems, Unit]
    def delete(uid: Id[Record], expected: Bundle.Time)(using WriteTx): Either[Problems, Unit]
    def linking(kind: Goal.Link.Kind, refs: Vector[Subject])(using ReadTx): Either[Problems, Vector[Goal.Link]]
    def unlinked(kind: Goal.Link.Kind, refs: Vector[Subject])(using WriteTx): Either[Problems, Vector[Goal.Link]]
    def followed(kind: Goal.Link.Kind, from: Subject, to: Subject)(using
        WriteTx
    ): Either[Problems, Vector[Goal.Link]]
    def link(uid: Id[Record], link: StoredGoal.Link, at: Bundle.Time)(using WriteTx, Creator): Either[Problems, Unit]
    def unlink(uid: Id[Record], kind: Goal.Link.Kind, ref: Subject, at: Bundle.Time)(using
        WriteTx
    ): Either[Problems, Removal]

  enum Removal derives CanEqual:
    case Removed, Absent

  trait References:
    def linking(kind: Goal.Link.Kind, refs: Vector[Subject])(using ReadTx): Either[Problems, Vector[Goal.Link]]
    def unlinked(kind: Goal.Link.Kind, refs: Vector[Subject])(using WriteTx): Either[Problems, Vector[Goal.Link]]
    def followed(kind: Goal.Link.Kind, from: Subject, to: Subject)(using
        WriteTx
    ): Either[Problems, Vector[Goal.Link]]

  object References:
    def apply(repository: Repository): References = Stored(repository)

    final private class Stored(repository: Repository) extends References:
      def linking(kind: Goal.Link.Kind, refs: Vector[Subject])(using ReadTx): Either[Problems, Vector[Goal.Link]] =
        repository.linking(kind, refs)
      def unlinked(kind: Goal.Link.Kind, refs: Vector[Subject])(using WriteTx): Either[Problems, Vector[Goal.Link]] =
        repository.unlinked(kind, refs)
      def followed(kind: Goal.Link.Kind, from: Subject, to: Subject)(using
          WriteTx
      ): Either[Problems, Vector[Goal.Link]] = repository.followed(kind, from = from, to = to)

    trait Kept:
      def restore(): Unit

    def listed(links: Vector[Goal.Link]): Vector[Goal.Link] =
      links.sortBy(link => (link.goal, Goal.Slug.lift.carried(link.ref)))(using
        Ordering.Tuple2(using Goal.Slug.listed, Goal.Slug.listed)
      )

    final class InMemory(state: SharedState[State], site: Carried.Site) extends References:
      def kept: Kept =
        val before = state.get()
        () => state.set(before)

      def linking(kind: Goal.Link.Kind, refs: Vector[Subject])(using ReadTx): Either[Problems, Vector[Goal.Link]] =
        Right(listed(found(state.get(), kind, refs.toSet)))

      def unlinked(kind: Goal.Link.Kind, refs: Vector[Subject])(using WriteTx): Either[Problems, Vector[Goal.Link]] =
        state.joined {
          val named = refs.toSet
          val before = state.get()
          val gone = found(before, kind, named)
          val touched = gone.map(_.goal).toSet
          val at = Bundle.Time.now(site.clock)
          state.set(
            before
              .modify(_.goals)
              .using(
                _.map(goal =>
                  if !touched(goal.goal.slug) then goal
                  else
                    goal
                      .modify(_.links)
                      .using(_.filterNot(link => link.kind == kind && named(link.ref)))
                      .modify(_.mark.updated)
                      .setTo(at)
                )
              )
          )
          Right(listed(gone))
        }

      def followed(kind: Goal.Link.Kind, from: Subject, to: Subject)(using
          WriteTx
      ): Either[Problems, Vector[Goal.Link]] =
        state.joined {
          val before = state.get()
          val moving = before.goals.filter(goal =>
            goal.links.exists(link => link.kind == kind && link.ref == from) &&
              !goal.links.exists(link => link.kind == kind && link.ref == to)
          )
          val moved = moving.map(_.mark.uid).toSet
          state.set(
            before
              .modify(_.goals)
              .using(
                _.map(goal =>
                  if !moved(goal.mark.uid) then goal
                  else
                    goal
                      .modify(_.links)
                      .using(
                        _.map(link =>
                          if link.kind == kind && link.ref == from then link.modify(_.ref).setTo(to) else link
                        )
                      )
                )
              )
          )
          Right(listed(moving.map(goal => Goal.Link(goal.goal.slug, kind, to))))
        }

    private def found(state: State, kind: Goal.Link.Kind, refs: Set[Subject]): Vector[Goal.Link] =
      state.goals.flatMap(goal =>
        goal.links.collect {
          case link if link.kind == kind && refs(link.ref) => Goal.Link(goal.goal.slug, kind, link.ref)
        }
      )

  def apply(transactor: Transactor, repository: Repository): GoalService = Implementation(transactor, repository)
  final private class Implementation(transactor: Transactor, repository: Repository) extends GoalService:
    def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], Goal.Slug]] =
      transactor.read(repository.labels(uids))
    def snapshot: Either[Problems, State] = transactor.read(repository.snapshot)
    def tally: Either[Problems, Tally] = transactor.read(repository.tally)
    def known(slug: Goal.Slug): Either[Problems, Boolean] = transactor.read(repository.known(slug))
    def canonical(slug: Goal.Slug): Either[Problems, Goal.Slug] = snapshot.map(State.canonical(_, slug))
    def queueLinks(slug: Goal.Slug): Either[Problems, Vector[QueueItem.Text]] =
      transactor.read(repository.queueLinks(slug))
    def worklist(items: Vector[QueueItem]): Either[Problems, Worklist] =
      transactor.read(repository.worklist(items.map(item => QueueItem.Id.written(item.id)), items.flatMap(_.goal)))
    def put(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] =
      transactor.write(repository.put(value, expected))
    def imported(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] =
      transactor.write(repository.carried(value, expected))
    def rename(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.rename(uid, slug, at))
    def alias(value: StoredGoal.Alias)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.alias(value))
    def delete(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.delete(uid, expected))

  final class InMemory(state: SharedState[State], identity: IdentityExchange, site: Carried.Site) extends GoalService:
    def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], Goal.Slug]] =
      Right(
        state.get().goals.filter(value => uids(value.mark.uid)).map(value => value.mark.uid -> value.goal.slug).toMap
      )
    def snapshot: Either[Problems, State] = Right(State.ordered(state.get()))
    def tally: Either[Problems, Tally] = Right(Tally.of(state.get().goals))
    def known(slug: Goal.Slug): Either[Problems, Boolean] = Right(state.get().goals.exists(_.goal.slug == slug))
    def canonical(slug: Goal.Slug): Either[Problems, Goal.Slug] = Right(State.canonical(state.get(), slug))
    def queueLinks(slug: Goal.Slug): Either[Problems, Vector[QueueItem.Text]] = Right(
      State
        .located(state.get(), slug)
        .toVector
        .flatMap(_.links.collect {
          case link if link.kind == Goal.Link.Kind.QueueItem => QueueItem.Text.lift.carried(link.ref)
        })
        .sortBy(Goal.Slug.lift.carried(_))(using Goal.Slug.listed)
    )
    def worklist(items: Vector[QueueItem]): Either[Problems, Worklist] =
      Right(Worklist.of(state.get(), items.map(item => QueueItem.Id.written(item.id)), items.flatMap(_.goal)))
    def put(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] =
      stored(value, expected, Provenance.Local)
    def imported(value: StoredGoal, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] =
      stored(value, expected, Provenance.Carried)
    private def stored(
        value: StoredGoal,
        expected: Option[Bundle.Time],
        provenance: Provenance
    )(using Creator): Either[Problems, Unit] =
      state.atomically {
        val before = state.get()
        val held = before.goals.find(_.mark.uid == value.mark.uid)
        if held.map(_.mark.updated) != expected || held.exists(_.goal.slug != value.goal.slug) then
          refused(Refused.Concurrent)
        else if before.goals.exists(g =>
            g.goal.slug == value.goal.slug && g.mark.uid != value.mark.uid
          ) || before.aliases
            .exists(a => a.alias == value.goal.slug && a.goalUid != value.mark.uid)
        then refused(Refused.Concurrent)
        else
          val kept = held.fold(value)(old =>
            val incoming = provenance match
              case Provenance.Local =>
                value
                  .modify(_.mark.origin)
                  .setTo(old.mark.origin)
                  .modify(_.createdAt)
                  .setTo(old.createdAt)
              case Provenance.Carried => value
            incoming
              .modify(_.mark.creator)
              .setTo(old.mark.creator)
              .modify(_.links)
              .using(incoming =>
                old.links ++ incoming.filterNot(link =>
                  old.links.exists(held => held.kind == link.kind && held.ref == link.ref)
                )
              )
              .modify(_.schedules)
              .using(incoming =>
                old.schedules ++ incoming.filterNot(schedule => old.schedules.exists(_.kind == schedule.kind))
              )
          )
          state.set(before.modify(_.goals).using(rows => rows.filterNot(_.mark.uid == kept.mark.uid) :+ kept))
          if held.isEmpty then identity.revive(value.mark.uid) else Right(())
      }
    def rename(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)(using Creator): Either[Problems, Unit] =
      state.atomically {
        val before = state.get()
        before.goals.find(_.mark.uid == uid) match
          case None      => refused(Refused.Missing)
          case Some(old) =>
            if before.goals.exists(_.goal.slug == slug) || before.aliases.exists(a =>
                a.alias == slug && a.goalUid != uid
              )
            then refused(Refused.Taken)
            else
              val changed = old.modify(_.goal.slug).setTo(slug).modify(_.mark.updated).setTo(at)
              state.set(
                State(
                  before.goals.map(g => if g.mark.uid == uid then changed else g),
                  before.aliases.filterNot(_.alias == slug) :+ StoredGoal.Alias(old.goal.slug, uid, at)
                )
              )
              Right(())
      }
    def alias(value: StoredGoal.Alias)(using Creator): Either[Problems, Unit] = state.atomically {
      val before = state.get()
      if !before.goals.exists(_.mark.uid == value.goalUid) then refused(Refused.Missing)
      else
        if !before.goals.exists(_.goal.slug == value.alias) && !before.aliases.exists(_.alias == value.alias) then
          state.set(before.modify(_.aliases).using(_ :+ value))
        Right(())
    }
    def delete(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit] = state.atomically {
      val before = state.get()
      if !before.goals.exists(g => g.mark.uid == uid && g.mark.updated == expected) then refused(Refused.Concurrent)
      else
        state.set(
          State(
            before.goals
              .filterNot(_.mark.uid == uid)
              .map(g => if g.parentUid.contains(uid) then g.modify(_.parentUid).setTo(None) else g),
            before.aliases.filterNot(_.goalUid == uid)
          )
        )
        before.goals.find(_.mark.uid == uid) match
          case None      => refused(Refused.Missing)
          case Some(old) =>
            identity.bury(
              Tombstone(
                uid,
                Record.Kind("goal"),
                old.mark.origin,
                Record.Time.lift.carried(Bundle.Time.now(site.clock))
              )
            )
    }
