package com.histmersion
package domain.automation.focus

import domain.automation.subjects.Goal
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}

import scala.annotation.tailrec

object GoalFocus:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def limited(max: Count): Option[Count] = Option.when(unwrap(max) > 0)(max)
    def size(of: Iterable[?]): Count = carry(of.size)
    def first[A](values: Vector[A], count: Count): Vector[A] = values.take(unwrap(count).max(0))
    private[focus] def counted(count: Count): Int = unwrap(count).max(0)
    private[focus] def limit(count: Count): Int = unwrap(count)

  type Level = Level.T
  object Level extends Newtype[Int, Pure]:
    def none: Level = Level(0)
    private[focus] def counted(level: Level): Int = unwrap(level)
    def standing(priority: Level, pin: Pin): Level = pin match
      case Pin.Pinned   => carry(unwrap(priority) + 1000)
      case Pin.Unpinned => priority

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def at(clock: Clock): At = carry(clock.instant())
    private[focus] def millis(at: At): Long = unwrap(at).toEpochMilli

  enum Pin derives CanEqual:
    case Pinned, Unpinned

  enum Active derives CanEqual:
    case Active, Inactive

  enum Stage(val wire: Stage.Wire) derives CanEqual:
    case Reviewing extends Stage(Stage.Wire("reviewing"))
    case Compiling extends Stage(Stage.Wire("compiling"))
    case Ready extends Stage(Stage.Wire("ready"))
    case Gathering extends Stage(Stage.Wire("gathering"))

  object Stage:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  final case class Facts(
      goal: Goal.Slug,
      parent: Option[Goal.Slug],
      created: At,
      sources: Count,
      articles: Count,
      planned: Count,
      unreviewed: Count,
      compileOpen: Count,
      pin: Pin,
      priority: Level,
      active: Active
  ) derives CanEqual

  enum Why derives CanEqual:
    case Pinned
    case Kept(stage: Stage)
    case Displaced(stage: Stage, over: Goal.Slug)
    case Chosen(stage: Stage)
    case Full(stage: Stage, max: Count)

  final case class Placed(goal: Goal.Slug, stage: Stage, why: Why) derives CanEqual

  final case class Plan(active: Vector[Placed], queued: Vector[Placed]) derives CanEqual

  def stage(facts: Facts, minSources: Count): Stage =
    if Count.counted(facts.unreviewed) > 0 then Stage.Reviewing
    else if Count.counted(facts.compileOpen) > 0 then Stage.Compiling
    else if Count.counted(facts.articles) + Count.counted(facts.planned) > 0 ||
      Count.counted(facts.sources) >= Count.counted(minSources).max(1)
    then Stage.Ready
    else Stage.Gathering

  def plan(facts: Vector[Facts], max: Option[Count], minSources: Count): Plan =
    val staged = facts.sortBy(found => Words.slug(found.goal)).map(found => found -> stage(found, minSources))
    val roots = staged.map((found, _) => found.goal -> root(found.goal, facts)).toMap
    val pinned = staged.filter((found, _) => found.pin == Pin.Pinned)
    val others = staged.filter((found, _) => found.pin == Pin.Unpinned)
    val slots = (max.fold(Int.MaxValue)(Count.limit).max(0) - pinned.size).max(0)
    val (kept, rest) = others.partition((found, _) => found.active == Active.Active)
    def ranked(entries: Vector[(Facts, Stage)], chosen: Vector[Goal.Slug]): Vector[(Facts, Stage)] =
      GoalFocus.ranked(entries, chosen, roots)
    val keeping = ranked(kept, pinned.map(_._1.goal)).take(slots)
    val dropped = ranked(kept, pinned.map(_._1.goal)).drop(slots)
    @tailrec def displace(
        incumbents: Vector[(Facts, Stage)],
        challengers: Vector[(Facts, Stage)],
        swaps: Vector[(Facts, Stage, Goal.Slug)]
    ): (Vector[(Facts, Stage)], Vector[(Facts, Stage, Goal.Slug)]) =
      val weakest = incumbents.filter(_._2 == Stage.Gathering).lastOption
      val strongest = challengers.find((_, stage) => stage == Stage.Reviewing || stage == Stage.Compiling)
      (weakest, strongest) match
        case (Some(out), Some(in)) =>
          displace(
            incumbents = incumbents.filterNot(_._1.goal == out._1.goal),
            challengers = challengers.filterNot(_._1.goal == in._1.goal),
            swaps = swaps :+ (in._1, in._2, out._1.goal)
          )
        case (None, _) | (_, None) => (incumbents, swaps)
    val challengers = ranked(rest ++ dropped, (pinned ++ keeping).map(_._1.goal))
    val (stayed, swaps) = displace(incumbents = keeping, challengers = challengers, swaps = Vector.empty)
    val ousted = keeping.filterNot(found => stayed.exists(_._1.goal == found._1.goal))
    @tailrec def fill(
        open: Int,
        waiting: Vector[(Facts, Stage)],
        chosen: Vector[(Facts, Stage)]
    ): Vector[(Facts, Stage)] =
      if open <= 0 then chosen
      else
        ranked(waiting, (pinned ++ stayed ++ chosen).map(_._1.goal)).headOption match
          case None       => chosen
          case Some(next) =>
            fill(open = open - 1, waiting = waiting.filterNot(_._1.goal == next._1.goal), chosen = chosen :+ next)
    val taken = swaps.map(_._1.goal).toSet
    val free = slots - stayed.size - swaps.size
    val pool = challengers.filterNot(found => taken.contains(found._1.goal)) ++ ousted
    val filled = fill(open = free, waiting = pool, chosen = Vector.empty)
    val active =
      pinned.map((found, stage) => Placed(found.goal, stage, Why.Pinned)) ++
        stayed.map((found, stage) => Placed(found.goal, stage, Why.Kept(stage))) ++
        swaps.map((found, stage, over) => Placed(found.goal, stage, Why.Displaced(stage, over))) ++
        filled.map((found, stage) => Placed(found.goal, stage, Why.Chosen(stage)))
    val chosen = active.map(_.goal).toSet
    val queued = ranked(pool.filterNot(found => chosen.contains(found._1.goal)), active.map(_.goal))
      .map((found, stage) => Placed(found.goal, stage, Why.Full(stage, max.getOrElse(Count.none))))
    Plan(active = active, queued = queued)

  private def ranked(
      entries: Vector[(Facts, Stage)],
      chosen: Vector[Goal.Slug],
      roots: Map[Goal.Slug, Goal.Slug]
  ): Vector[(Facts, Stage)] =
    entries.sortBy((found, stage) =>
      (
        stage.ordinal,
        if chosen.exists(goal => roots.get(goal) == roots.get(found.goal)) then 0 else 1,
        -Level.counted(found.priority),
        -Count.counted(found.sources),
        At.millis(found.created),
        Words.slug(found.goal)
      )
    )

  private def root(goal: Goal.Slug, facts: Vector[Facts]): Goal.Slug =
    val parents = facts.map(found => found.goal -> found.parent).toMap
    @tailrec def climb(at: Goal.Slug, seen: Set[Goal.Slug]): Goal.Slug =
      parents.get(at).flatten match
        case Some(up) if !seen.contains(up) && parents.contains(up) => climb(up, seen + at)
        case Some(_) | None                                         => at
    climb(goal, Set.empty)

  private object Words extends Newtype[String, Pure]:
    private[GoalFocus] def slug(goal: Goal.Slug): String = unwrap(lift.carried(goal))
