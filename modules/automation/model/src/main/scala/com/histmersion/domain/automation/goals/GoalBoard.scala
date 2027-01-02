package com.histmersion
package domain.automation.goals

import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.entity.Id
import kernel.Newtype
import util.data.exchange.Bundle
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

import scala.annotation.tailrec

object GoalBoard:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def size(of: Iterable[?]): Count = carry(of.size)
    def total(counts: Vector[Count]): Count = carry(counts.map(unwrap).sum)
    def left(all: Count, open: Count): Count = carry((unwrap(all) - unwrap(open)).max(0))
    private[goals] def number(count: Count): Int = unwrap(count)

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]:
    def root: Depth = Depth(0)
    def below(depth: Depth): Depth = carry(unwrap(depth) + 1)
    private[goals] def number(depth: Depth): Int = unwrap(depth)

  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[goals] def back(days: Days, from: Instant): Instant =
      from.minus(unwrap(days).max(0).toLong, ChronoUnit.DAYS)

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def since(clock: Clock, window: Days): At = carry(Days.back(window, clock.instant()))
    private[goals] def reached(time: Bundle.Time, since: At): Boolean =
      !unwrap(lift.carried(time)).isBefore(unwrap(since))

  type Priority = Priority.T
  object Priority extends Newtype[Int, Pure]:
    def none: Priority = Priority(0)
    def of(level: GoalFocus.Level): Priority = lift.rewrapped(level)
    private[goals] def rank(priority: Priority): Int = unwrap(priority)

  final case class Settings(recentDays: Days, depthShown: Depth) derives CanEqual

  final case class Progress(done: Count, total: Count) derives CanEqual

  object Progress:
    def none: Progress = Progress(done = Count.none, total = Count.none)

    def of(facts: ObjectiveProgress.Facts): Progress =
      val total = Count.lift.rewrapped(facts.articles)
      Progress(done = Count.left(all = total, open = Count.lift.rewrapped(facts.unreviewed)), total = total)

    def summed(parts: Vector[Progress]): Progress =
      Progress(done = Count.total(parts.map(_.done)), total = Count.total(parts.map(_.total)))

  final case class Focus(pin: GoalFocus.Pin, active: GoalFocus.Active, priority: Priority) derives CanEqual

  object Focus:
    def none: Focus = Focus(pin = GoalFocus.Pin.Unpinned, active = GoalFocus.Active.Inactive, priority = Priority.none)
    def of(row: FocusService.Row): Focus =
      Focus(pin = row.pin, active = row.active, priority = Priority.of(row.priority))

  final case class Facts(progress: Progress, sources: Count, focus: Focus, working: Count) derives CanEqual

  object Facts:
    def none: Facts = Facts(progress = Progress.none, sources = Count.none, focus = Focus.none, working = Count.none)

  final case class Recent(article: Subject, linkedAt: Bundle.Time) derives CanEqual

  final case class Spread(status: Goal.Status, count: Count) derives CanEqual

  final case class Placed(goal: StoredGoal, parent: Option[Goal.Slug], depth: Depth)

  final case class Card(
      goal: StoredGoal,
      parent: Option[Goal.Slug],
      depth: Depth,
      facts: Facts,
      rollup: Progress,
      spread: Vector[Spread],
      working: Count,
      recent: Vector[Recent],
      recentWithin: Count
  )

  final case class Lane(root: Option[Goal.Slug], cards: Vector[Card])

  def columns: Vector[Goal.Status] = Goal.Status.values.toVector

  def recent(goal: StoredGoal, since: At): Vector[Recent] =
    goal.links
      .filter(link => link.kind == Goal.Link.Kind.Article && At.reached(link.createdAt, since))
      .map(link => Recent(article = link.ref, linkedAt = link.createdAt))
      .distinctBy(_.article)
      .sortBy(found => (found.linkedAt, Goal.Slug.lift.carried(found.article)))(using
        Ordering.Tuple2(using summon[Ordering[Bundle.Time]].reverse, Goal.Slug.listed)
      )

  def ordering(facts: Map[Goal.Slug, Facts]): Ordering[StoredGoal] =
    Ordering.by((goal: StoredGoal) =>
      val found = facts.getOrElse(goal.goal.slug, Facts.none)
      val pinned = found.focus.pin match
        case GoalFocus.Pin.Pinned   => 0
        case GoalFocus.Pin.Unpinned => 1
      val active = found.focus.active match
        case GoalFocus.Active.Active   => 0
        case GoalFocus.Active.Inactive => 1
      (pinned, -Priority.rank(found.focus.priority), active, goal.goal.slug)
    )(using Ordering.Tuple4(using Ordering.Int, Ordering.Int, Ordering.Int, Goal.Slug.listed))

  def placed(state: GoalService.State, order: Ordering[StoredGoal]): Vector[Placed] =
    val uids = state.goals.map(_.mark.uid).toSet
    val slugs: Map[Id[Record], Goal.Slug] = state.goals.map(goal => goal.mark.uid -> goal.goal.slug).toMap
    val children: Map[Id[Record], Vector[StoredGoal]] = state.goals
      .flatMap(goal => goal.parentUid.filter(uids.contains).map(_ -> goal))
      .groupMap(_._1)(_._2)
      .view
      .mapValues(_.sorted(using order))
      .toMap
    val roots = state.goals.filter(_.parentUid.forall(parent => !uids.contains(parent))).sorted(using order)
    val everyone = state.goals.sorted(using order)
    @tailrec
    def walk(pending: List[Placed], seen: Set[Id[Record]], rows: Vector[Placed]): Vector[Placed] = pending match
      case row :: rest =>
        if seen.contains(row.goal.mark.uid) then walk(rest, seen, rows)
        else
          val below = children
            .getOrElse(row.goal.mark.uid, Vector.empty)
            .map(child => Placed(child, Some(row.goal.goal.slug), Depth.below(row.depth)))
            .toList
          walk(below ::: rest, seen + row.goal.mark.uid, rows :+ row)
      case Nil => rows
    val start = (roots ++ everyone).map(goal => Placed(goal, goal.parentUid.flatMap(slugs.get), Depth.root))
    walk(start.toList, Set.empty, Vector.empty)

  private[goals] def descendants(rows: Vector[Placed], at: Int): Vector[Placed] =
    rows
      .lift(at)
      .fold(Vector.empty)(row =>
        rows.drop(at + 1).takeWhile(next => Depth.number(next.depth) > Depth.number(row.depth))
      )

  def lanes(state: GoalService.State, facts: Map[Goal.Slug, Facts], since: At): Vector[Lane] =
    val rows = placed(state, ordering(facts))
    val cards = rows.indices.toVector.map(at => card(rows, at, facts, since))
    val starts = rows.indices.toVector.filter(at => Depth.number(rows(at).depth) == 0)
    val groups = starts.map(start => cards.slice(start, starts.find(_ > start).getOrElse(cards.size)))
    val nested = groups.filter(_.size > 1)
    val alone = groups.filter(_.size == 1).flatten
    nested.flatMap(group => group.headOption.map(root => Lane(Some(root.goal.goal.slug), group))) ++
      Option.when(alone.nonEmpty)(Lane(None, alone)).toVector

  private def card(rows: Vector[Placed], at: Int, facts: Map[Goal.Slug, Facts], since: At): Card =
    val row = rows(at)
    val below = descendants(rows, at)
    val subtree = row +: below
    def of(placed: Placed): Facts = facts.getOrElse(placed.goal.goal.slug, Facts.none)
    Card(
      goal = row.goal,
      parent = row.parent,
      depth = row.depth,
      facts = of(row),
      rollup = Progress.summed(subtree.map(of(_).progress)),
      spread = columns.map(status => Spread(status, Count.size(below.filter(_.goal.goal.status == status)))),
      working = Count.total(subtree.map(of(_).working)),
      recent = recent(row.goal, since),
      recentWithin = Count.size(subtree.flatMap(placed => recent(placed.goal, since)).map(_.article).distinct)
    )
