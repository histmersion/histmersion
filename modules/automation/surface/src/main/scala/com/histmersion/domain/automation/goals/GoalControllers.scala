package com.histmersion
package domain.automation.goals

import api.automation.goals.{Goal as WireGoal, GoalOperations}
import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.{Newtype, Refusal}
import operations.registry.{Caller, RequestedCreator}
import util.data.exchange.Bundle
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class GoalControllers(
    goals: GoalService,
    records: GoalRecordService,
    queues: QueueService,
    titles: GoalsFile.Titles,
    limits: GoalControllers.Limits
):
  def file: Either[Problems, GoalsFile] = GoalControllers.file(goals, queues, titles)

  def exported: Either[Problems, Markdown] = file.map(found => Markdown.lift.carried(found.text))

  def list(
      status: Option[WireGoal.Status],
      limit: Option[WireGoal.Count],
      offset: Option[WireGoal.Count]
  ): Either[Problems, WireGoal.List] =
    for
      known <- status.fold(Right(None))(word => GoalControllers.status(word).map(Some(_)))
      state <- goals.snapshot
    yield
      val listed = GoalService.State.listed(state, known)
      val size = limits.size(limit)
      val from = GoalControllers.Limits.from(offset)
      val shown = listed.drop(from).take(size)
      WireGoal.List(
        total = WireGoal.Count.lift.carried(GoalControllers.Number.of(listed.size)),
        goals = shown.map(goal => GoalControllers.wire(goal, GoalService.State.parent(state, goal))),
        offset = WireGoal.Count.lift.carried(GoalControllers.Number.of(from)),
        next = Option
          .when(shown.nonEmpty && from + shown.size < listed.size)(from + shown.size)
          .map(at => WireGoal.Count.lift.carried(GoalControllers.Number.of(at)))
      )

  def get(slug: WireGoal.Slug): Either[Problems, WireGoal] =
    goals.snapshot.flatMap(state => shown(state, GoalControllers.slug(slug)))

  def view(slug: WireGoal.Slug): Either[Problems, WireGoal.View] =
    for
      state <- goals.snapshot
      goal <- GoalRecordService.located(state, GoalControllers.slug(slug))
      items <- queues.snapshot
      lines <- linesOf(goal, items)
    yield WireGoal.View(
      goal = GoalControllers.wire(goal, GoalService.State.parent(state, goal)),
      children =
        GoalService.State.children(state, goal).map(child => GoalControllers.wire(child, Some(goal.goal.slug))),
      links = lines,
      plan = goal.plan.map(GoalControllers.plan),
      budgetUsd = goal.budgetUsd.map(WireGoal.Budget.lift.carried(_))
    )

  def put(slug: WireGoal.Slug, asked: WireGoal.Put, caller: Caller): Either[Problems, WireGoal] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      status <- asked.status.fold(Right(Goal.Status.Planned))(GoalControllers.status)
      start <- GoalControllers.year(asked.periodStart)
      end <- GoalControllers.year(asked.periodEnd)
      written <- records.put(
        GoalControllers.slug(slug),
        GoalRecordService.Put(
          title = Goal.Title.lift.carried(asked.title),
          status = status,
          notes = asked.notes.map(StoredGoal.Notes.lift.carried(_)),
          tags = asked.tags.getOrElse(Vector.empty).map(StoredGoal.Tag.lift.carried(_)),
          regions = asked.regions.getOrElse(Vector.empty).map(StoredGoal.Region.lift.carried(_)),
          start = start,
          end = end,
          parent = asked.parentSlug.map(GoalControllers.slug)
        )
      )(using creator)
      state <- goals.snapshot
      answer <- shown(state, written)
    yield answer

  def patch(slug: WireGoal.Slug, asked: WireGoal.Patch, caller: Caller): Either[Problems, WireGoal] =
    for
      creator <- RequestedCreator.of(caller)
      status <- asked.status.fold(Right(None))(word => GoalControllers.status(word).map(Some(_)))
      start <- GoalControllers.year(asked.periodStart)
      end <- GoalControllers.year(asked.periodEnd)
      written <- records.patch(
        GoalControllers.slug(slug),
        GoalRecordService.Patch(
          title = asked.title.map(Goal.Title.lift.carried(_)),
          status = status,
          notes = asked.notes.map(StoredGoal.Notes.lift.carried(_)),
          tags = asked.tags.map(_.map(StoredGoal.Tag.lift.carried(_))),
          regions = asked.regions.map(_.map(StoredGoal.Region.lift.carried(_))),
          start = start,
          end = end,
          parent = asked.parentSlug.map(GoalControllers.slug),
          budget = asked.budgetUsd.map(StoredGoal.Budget.lift.carried(_))
        )
      )(using creator)
      state <- goals.snapshot
      answer <- shown(state, written)
    yield answer

  def delete(slug: WireGoal.Slug, caller: Caller): Either[Problems, WireGoal.Deleted] =
    for
      creator <- RequestedCreator.of(caller)
      gone <- records.delete(GoalControllers.slug(slug))(using creator)
    yield WireGoal.Deleted(slug = WireGoal.Slug.lift.carried(gone), deleted = WireGoal.Done(literal = true))

  def rename(slug: WireGoal.Slug, asked: WireGoal.Rename, caller: Caller): Either[Problems, WireGoal.Renamed] =
    for
      creator <- RequestedCreator.of(caller)
      done <- records.rename(slug = GoalControllers.slug(slug), to = GoalControllers.slug(asked.to))(using creator)
    yield WireGoal.Renamed(
      entity = WireGoal.Renamed.Entity.Goal,
      from = WireGoal.Slug.lift.carried(done.from),
      to = WireGoal.Slug.lift.carried(done.to),
      rewritten = Vector.empty
    )

  def link(slug: WireGoal.Slug, asked: WireGoal.LinkAdd, caller: Caller): Either[Problems, WireGoal.Link] =
    val kind = GoalControllers.kind(asked.kind)
    val ref = Subject.lift.carried(asked.ref)
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      written <- records.link(GoalControllers.slug(slug), kind, ref, asked.note.map(StoredGoal.Notes.lift.carried(_)))(
        using creator
      )
      state <- goals.snapshot
      goal <- GoalRecordService.located(state, written)
      items <- queues.snapshot
      lines <- linesOf(goal, items)
      found <- lines
        .find(line => line.kind == asked.kind && line.ref == asked.ref)
        .toRight(NonEmptyVector.one(GoalRecordService.Refused.Missing(written)))
    yield found

  def unlink(
      slug: WireGoal.Slug,
      kind: GoalOperations.Kind,
      ref: WireGoal.Link.Ref,
      caller: Caller
  ): Either[Problems, WireGoal.Link.Removed] =
    for
      creator <- RequestedCreator.of(caller)
      known <- Goal.Link.Kind
        .read(Goal.Link.Kind.Wire.lift.carried(kind))
        .toRight(NonEmptyVector.one(GoalControllers.Problem.UnknownKind(kind)))
      removal <- records.unlink(GoalControllers.slug(slug), known, Subject.lift.carried(ref))(using creator)
    yield WireGoal.Link.Removed(removal match
      case GoalService.Removal.Removed => WireGoal.Done(literal = true)
      case GoalService.Removal.Absent  => WireGoal.Done(literal = false))

  private def shown(state: GoalService.State, slug: Goal.Slug): Either[Problems, WireGoal] =
    GoalRecordService
      .located(state, slug)
      .map(goal => GoalControllers.wire(goal, GoalService.State.parent(state, goal)))

  private def linesOf(
      goal: StoredGoal,
      items: Vector[QueueItem]
  ): Either[Problems, Vector[WireGoal.Link]] =
    val single = GoalService.State(Vector(goal), Vector.empty)
    GoalsFile.titled(single, titles).map { titled =>
      val entry = GoalsFile.of(single, items, titled).entries.flatMap(_.lines)
      entry
        .sortBy(line =>
          (GoalControllers.rank(line.link.kind), line.link.createdAt, Goal.Slug.lift.carried(line.link.ref))
        )(using
          Ordering.Tuple3(using Ordering.Int, summon[Ordering[Bundle.Time]], Goal.Slug.listed)
        )
        .map(line =>
          WireGoal.Link(
            kind = GoalControllers.wire(line.link.kind),
            ref = WireGoal.Link.Ref.lift.carried(line.link.ref),
            note = line.link.note.map(WireGoal.Link.Note.lift.carried(_)),
            title = line.found.map(found => WireGoal.Link.Title.lift.carried(found.title)),
            createdAt = WireGoal.At.lift.carried(line.link.createdAt),
            queue = Option
              .when(line.link.kind == Goal.Link.Kind.QueueItem)(line.link.ref)
              .flatMap(ref => QueueItem.Id.fromReference(QueueItem.Text.lift.carried(ref)))
              .flatMap(id => items.find(_.id == id))
              .map(item => WireGoal.Link.Queue.lift.carried(item.list.wire))
          )
        )
    }

object GoalControllers:
  def file(goals: GoalService, queues: QueueService, titles: GoalsFile.Titles): Either[Problems, GoalsFile] =
    for
      state <- goals.snapshot
      items <- queues.snapshot
      titled <- GoalsFile.titled(state, titles)
    yield GoalsFile.of(state, items, titled)

  final case class Limits(page: Limits.Size, most: Limits.Size):
    private[goals] def size(asked: Option[WireGoal.Count]): Int =
      Limits.Size.bounded(asked = asked.fold(page)(Limits.Size.lift.carried(_)), most = most)

  object Limits:
    type Size = Size.T
    object Size extends Newtype[Int, Pure]:
      private[goals] def bounded(asked: Size, most: Size): Int = unwrap(asked).max(1).min(unwrap(most).max(1))
      private[goals] def skipped(offset: Option[WireGoal.Count]): Int =
        offset.fold(0)(count => unwrap(lift.carried(count)).max(0))

    private[goals] def from(offset: Option[WireGoal.Count]): Int = Size.skipped(offset)

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownStatus(word: WireGoal.Status)
    case UnknownKind(word: GoalOperations.Kind)
    case Malformed(newtype: Newtype.Name)

    def outcome: Outcome = Outcome.Usage

  private[goals] type Number = Number.T
  private[goals] object Number extends Newtype[Int, Pure]:
    private[goals] def of(value: Int): Number = carry(value)

  def slug(asked: WireGoal.Slug): Goal.Slug =
    val carried = Goal.Slug.lift.carried(asked)
    Goal.Slug.stated(carried).getOrElse(carried)

  def status(word: WireGoal.Status): Either[Problems, Goal.Status] =
    Goal.Status
      .read(Goal.Status.Wire.lift.carried(word))
      .toRight(NonEmptyVector.one(Problem.UnknownStatus(word)))

  def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked.fold(Right(None))(written => Year.lift.parsed(written).map(Some(_)).left.map(refused))

  private def refused[T](refusal: Refusal[T]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  def kind(asked: WireGoal.Link.Kind): Goal.Link.Kind = asked match
    case WireGoal.Link.Kind.Source    => Goal.Link.Kind.Source
    case WireGoal.Link.Kind.Article   => Goal.Link.Kind.Article
    case WireGoal.Link.Kind.Query     => Goal.Link.Kind.Query
    case WireGoal.Link.Kind.QueueItem => Goal.Link.Kind.QueueItem

  def wire(kind: Goal.Link.Kind): WireGoal.Link.Kind = kind match
    case Goal.Link.Kind.Source    => WireGoal.Link.Kind.Source
    case Goal.Link.Kind.Article   => WireGoal.Link.Kind.Article
    case Goal.Link.Kind.Query     => WireGoal.Link.Kind.Query
    case Goal.Link.Kind.QueueItem => WireGoal.Link.Kind.QueueItem

  private def rank(kind: Goal.Link.Kind): Int = kind match
    case Goal.Link.Kind.Source    => 0
    case Goal.Link.Kind.Article   => 1
    case Goal.Link.Kind.Query     => 2
    case Goal.Link.Kind.QueueItem => 3

  def wire(goal: StoredGoal, parent: Option[Goal.Slug]): WireGoal =
    WireGoal(
      slug = WireGoal.Slug.lift.carried(goal.goal.slug),
      title = WireGoal.Title.lift.carried(goal.goal.title),
      status = WireGoal.Status.lift.carried(goal.goal.status.wire),
      notes = goal.notes.map(WireGoal.Notes.lift.carried(_)),
      tags = goal.tags.map(WireGoal.Tag.lift.carried(_)),
      regions = goal.regions.map(WireGoal.Region.lift.carried(_)),
      periodStart = goal.period.flatMap(_.start).map(WireYear.lift.carried(_)),
      periodEnd = goal.period.flatMap(_.end).map(WireYear.lift.carried(_)),
      parentSlug = parent.map(WireGoal.Slug.lift.carried(_)),
      updatedAt = WireGoal.At.lift.carried(goal.mark.updated),
      creator = RequestedCreator.creation(goal.mark.creator),
      createdAt = WireGoal.At.lift.carried(goal.createdAt)
    )

  def plan(found: OpenWork.Plan): WireGoal.Plan =
    WireGoal.Plan(
      goal = WireGoal.Slug.lift.carried(found.goal),
      rationale = WireGoal.Plan.Text.lift.carried(found.rationale),
      subGoals = found.subGoals.map(sub =>
        WireGoal.Plan.SubGoal(
          slug = WireGoal.Slug.lift.carried(sub.slug),
          title = WireGoal.Plan.Text.lift.carried(sub.title),
          notes = sub.notes.map(WireGoal.Plan.Text.lift.carried(_)),
          tags = sub.tags.map(WireGoal.Plan.Text.lift.carried(_))
        )
      ),
      queries = found.queries.map(WireGoal.Plan.Text.lift.carried(_)),
      works = found.works.map(work =>
        WireGoal.Plan.Work(
          doi = WireGoal.Plan.Text.lift.carried(work.doi),
          title = work.title.map(WireGoal.Plan.Text.lift.carried(_)),
          year = work.year.map(WireGoal.Plan.Number.lift.carried(_)),
          authors = work.authors.map(WireGoal.Plan.Text.lift.carried(_)),
          citekey = work.citekey.map(WireGoal.Plan.Text.lift.carried(_)),
          inCorpus = WireGoal.Plan.Flag.lift.carried(work.inCorpus),
          isOa = WireGoal.Plan.Flag.lift.carried(work.isOa),
          why = WireGoal.Plan.Text.lift.carried(work.why)
        )
      ),
      dropped = found.dropped.map(WireGoal.Plan.Text.lift.carried(_))
    )
