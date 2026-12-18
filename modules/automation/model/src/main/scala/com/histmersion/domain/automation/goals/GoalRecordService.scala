package com.histmersion
package domain.automation.goals

import domain.automation.subjects.{Goal, Subject}
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried, Span}
import util.database.SharedState
import util.identity.{IdentityExchange, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

trait GoalRecordService:
  def put(slug: Goal.Slug, asked: GoalRecordService.Put)(using Creator): Either[Problems, Goal.Slug]
  def patch(slug: Goal.Slug, asked: GoalRecordService.Patch)(using Creator): Either[Problems, Goal.Slug]
  def delete(slug: Goal.Slug)(using Creator): Either[Problems, Goal.Slug]
  def rename(slug: Goal.Slug, to: Goal.Slug)(using Creator): Either[Problems, GoalRecordService.Renamed]
  def link(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject, note: Option[StoredGoal.Notes])(using
      Creator
  ): Either[Problems, Goal.Slug]
  def unlink(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject)(using
      Creator
  ): Either[Problems, GoalService.Removal]

object GoalRecordService:
  final case class Put(
      title: Goal.Title,
      status: Goal.Status,
      notes: Option[StoredGoal.Notes],
      tags: Vector[StoredGoal.Tag],
      regions: Vector[StoredGoal.Region],
      start: Option[Year],
      end: Option[Year],
      parent: Option[Goal.Slug]
  )

  final case class Patch(
      title: Option[Goal.Title],
      status: Option[Goal.Status],
      notes: Option[StoredGoal.Notes],
      tags: Option[Vector[StoredGoal.Tag]],
      regions: Option[Vector[StoredGoal.Region]],
      start: Option[Year],
      end: Option[Year],
      parent: Option[Goal.Slug],
      budget: Option[StoredGoal.Budget]
  )

  final case class Renamed(from: Goal.Slug, to: Goal.Slug)

  enum Refused extends Problem derives CanEqual:
    case Missing(slug: Goal.Slug)
    case Orphaned(parent: Goal.Slug)
    case Unnamed(slug: Goal.Slug)
    case Taken(slug: Goal.Slug)

    def outcome: Outcome = this match
      case Missing(_)               => Outcome.NotFound
      case Orphaned(_) | Unnamed(_) => Outcome.Usage
      case Taken(_)                 => Outcome.Conflict

  private def refused[A](value: Refused): Either[Problems, A] = Left(NonEmptyVector.one(value))

  def located(state: GoalService.State, slug: Goal.Slug): Either[Problems, StoredGoal] =
    GoalService.State.located(state, slug).toRight(NonEmptyVector.one(Refused.Missing(slug)))

  private def parentOf(state: GoalService.State, parent: Option[Goal.Slug]): Either[Problems, Option[Id[Record]]] =
    parent match
      case None        => Right(None)
      case Some(named) => located(state, named).map(found => Some(found.mark.uid)).left.map(_ => orphaned(named))

  private def orphaned(parent: Goal.Slug): Problems = NonEmptyVector.one(Refused.Orphaned(parent))

  private def period(start: Option[Year], end: Option[Year]): Either[Problems, Option[Span]] =
    if start.isEmpty && end.isEmpty then Right(None) else Span.from(start = start, end = end).map(Some(_))

  def written(
      state: GoalService.State,
      slug: Goal.Slug,
      asked: Put,
      fresh: => Carried.Mark,
      at: Bundle.Time
  ): Either[Problems, (StoredGoal, Option[Bundle.Time])] =
    for
      span <- period(start = asked.start, end = asked.end)
      parent <- parentOf(state, asked.parent)
      held = GoalService.State.located(state, slug)
      target <- held.fold(Goal.Slug.named(slug).toRight(NonEmptyVector.one(Refused.Unnamed(slug))))(found =>
        Right(found.goal.slug)
      )
    yield held match
      case Some(old) =>
        (
          old
            .modify(_.goal)
            .setTo(Goal(target, asked.title, asked.status))
            .modify(_.notes)
            .setTo(asked.notes)
            .modify(_.tags)
            .setTo(asked.tags)
            .modify(_.regions)
            .setTo(asked.regions)
            .modify(_.period)
            .setTo(span)
            .modify(_.parentUid)
            .setTo(parent)
            .modify(_.mark.updated)
            .setTo(at),
          Some(old.mark.updated)
        )
      case None =>
        val mark = fresh
        (
          StoredGoal(
            goal = Goal(target, asked.title, asked.status),
            mark = mark,
            createdAt = mark.updated,
            notes = asked.notes,
            tags = asked.tags,
            regions = asked.regions,
            period = span,
            parentUid = parent,
            plan = None,
            planApprovedAt = None,
            budgetUsd = None,
            links = Vector.empty,
            schedules = Vector.empty
          ),
          None
        )

  def patched(
      state: GoalService.State,
      slug: Goal.Slug,
      asked: Patch,
      at: Bundle.Time
  ): Either[Problems, (StoredGoal, Bundle.Time)] =
    for
      old <- located(state, slug)
      span <-
        if asked.start.isEmpty && asked.end.isEmpty then Right(old.period)
        else
          period(
            start = asked.start.orElse(old.period.flatMap(_.start)),
            end = asked.end.orElse(old.period.flatMap(_.end))
          )
      parent <- asked.parent.fold(Right(old.parentUid))(named => parentOf(state, Some(named)))
    yield (
      old
        .modify(_.goal.title)
        .using(title => asked.title.getOrElse(title))
        .modify(_.goal.status)
        .using(status => asked.status.getOrElse(status))
        .modify(_.notes)
        .using(notes => asked.notes.orElse(notes))
        .modify(_.tags)
        .using(tags => asked.tags.getOrElse(tags))
        .modify(_.regions)
        .using(regions => asked.regions.getOrElse(regions))
        .modify(_.period)
        .setTo(span)
        .modify(_.parentUid)
        .setTo(parent)
        .modify(_.budgetUsd)
        .using(budget => asked.budget.fold(budget)(StoredGoal.Budget.capped))
        .modify(_.mark.updated)
        .setTo(at),
      old.mark.updated
    )

  def renamed(state: GoalService.State, slug: Goal.Slug, to: Goal.Slug): Either[Problems, (StoredGoal, Goal.Slug)] =
    for
      old <- located(state, slug)
      target <- Goal.Slug.named(to).toRight(NonEmptyVector.one(Refused.Unnamed(to)))
      _ <-
        if state.goals.exists(_.goal.slug == target) ||
          state.aliases.exists(alias => alias.alias == target && alias.goalUid != old.mark.uid)
        then refused(Refused.Taken(target))
        else Right(())
    yield (old, target)

  def apply(transactor: Transactor, repository: GoalService.Repository, site: Carried.Site): GoalRecordService =
    Implementation(transactor, repository, site)

  final private class Implementation(transactor: Transactor, repository: GoalService.Repository, site: Carried.Site)
      extends GoalRecordService:
    def put(slug: Goal.Slug, asked: Put)(using creator: Creator): Either[Problems, Goal.Slug] =
      transactor.write {
        for
          state <- repository.snapshot
          planned <- written(state, slug, asked, site.fresh(creator), Bundle.Time.now(site.clock))
          _ <- repository.put(planned._1, planned._2)
        yield planned._1.goal.slug
      }

    def patch(slug: Goal.Slug, asked: Patch)(using Creator): Either[Problems, Goal.Slug] =
      transactor.write {
        for
          state <- repository.snapshot
          planned <- patched(state, slug, asked, Bundle.Time.now(site.clock))
          _ <- repository.put(planned._1, Some(planned._2))
        yield planned._1.goal.slug
      }

    def delete(slug: Goal.Slug)(using Creator): Either[Problems, Goal.Slug] =
      transactor.write {
        for
          state <- repository.snapshot
          old <- located(state, slug)
          _ <- repository.delete(old.mark.uid, old.mark.updated)
        yield old.goal.slug
      }

    def rename(slug: Goal.Slug, to: Goal.Slug)(using Creator): Either[Problems, Renamed] =
      transactor.write {
        for
          state <- repository.snapshot
          planned <- renamed(state, slug = slug, to = to)
          _ <- repository.rename(planned._1.mark.uid, planned._2, Bundle.Time.now(site.clock))
        yield Renamed(from = planned._1.goal.slug, to = planned._2)
      }

    def link(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject, note: Option[StoredGoal.Notes])(using
        Creator
    ): Either[Problems, Goal.Slug] =
      transactor.write {
        val at = Bundle.Time.now(site.clock)
        for
          state <- repository.snapshot
          old <- located(state, slug)
          _ <- repository.link(old.mark.uid, StoredGoal.Link(kind, ref, note, at), at)
        yield old.goal.slug
      }

    def unlink(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject)(using
        Creator
    ): Either[Problems, GoalService.Removal] =
      transactor.write {
        for
          state <- repository.snapshot
          old <- located(state, slug)
          removal <- repository.unlink(old.mark.uid, kind, ref, Bundle.Time.now(site.clock))
        yield removal
      }

  final class InMemory(state: SharedState[GoalService.State], identity: IdentityExchange, site: Carried.Site)
      extends GoalRecordService:
    private val goals = GoalService.InMemory(state, identity, site)

    def put(slug: Goal.Slug, asked: Put)(using creator: Creator): Either[Problems, Goal.Slug] =
      state.atomically {
        for
          planned <- written(state.get(), slug, asked, site.fresh(creator), Bundle.Time.now(site.clock))
          _ <- goals.put(planned._1, planned._2)
        yield planned._1.goal.slug
      }

    def patch(slug: Goal.Slug, asked: Patch)(using Creator): Either[Problems, Goal.Slug] =
      state.atomically {
        for
          planned <- patched(state.get(), slug, asked, Bundle.Time.now(site.clock))
          _ <- goals.put(planned._1, Some(planned._2))
        yield planned._1.goal.slug
      }

    def delete(slug: Goal.Slug)(using Creator): Either[Problems, Goal.Slug] =
      state.atomically {
        for
          old <- located(state.get(), slug)
          _ <- goals.delete(old.mark.uid, old.mark.updated)
        yield old.goal.slug
      }

    def rename(slug: Goal.Slug, to: Goal.Slug)(using Creator): Either[Problems, Renamed] =
      state.atomically {
        for
          planned <- renamed(state.get(), slug = slug, to = to)
          _ <- goals.rename(planned._1.mark.uid, planned._2, Bundle.Time.now(site.clock))
        yield Renamed(from = planned._1.goal.slug, to = planned._2)
      }

    def link(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject, note: Option[StoredGoal.Notes])(using
        Creator
    ): Either[Problems, Goal.Slug] =
      state.atomically {
        val at = Bundle.Time.now(site.clock)
        located(state.get(), slug).map { old =>
          val held = old.links.exists(link => link.kind == kind && link.ref == ref)
          val links =
            if held then
              old.links.map(link =>
                if link.kind == kind && link.ref == ref then link.modify(_.note).using(kept => note.orElse(kept))
                else link
              )
            else old.links :+ StoredGoal.Link(kind, ref, note, at)
          changed(old = old, next = StoredGoal.ordered(old.modify(_.links).setTo(links)), touched = !held, at)
          old.goal.slug
        }
      }

    def unlink(slug: Goal.Slug, kind: Goal.Link.Kind, ref: Subject)(using
        Creator
    ): Either[Problems, GoalService.Removal] =
      state.atomically {
        located(state.get(), slug).map { old =>
          val kept = old.links.filterNot(link => link.kind == kind && link.ref == ref)
          if kept.size == old.links.size then GoalService.Removal.Absent
          else
            changed(old = old, next = old.modify(_.links).setTo(kept), touched = true, Bundle.Time.now(site.clock))
            GoalService.Removal.Removed
        }
      }

    private def changed(old: StoredGoal, next: StoredGoal, touched: Boolean, at: Bundle.Time): Unit =
      val written = if touched then next.modify(_.mark.updated).setTo(at) else next
      state.set(
        state.get().modify(_.goals).using(_.map(goal => if goal.mark.uid == old.mark.uid then written else goal))
      )
