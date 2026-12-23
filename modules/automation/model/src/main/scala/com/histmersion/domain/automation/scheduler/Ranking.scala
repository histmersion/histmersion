package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}

import scala.annotation.tailrec

final case class Ranking(settings: Ranking.Settings):
  def ordered(
      entries: Vector[Ranking.Entry],
      recent: Vector[ManagerKindDefinition.JobType.Wire],
      gathering: Ranking.Slots,
      now: Manager.Time
  ): Vector[Ranking.Ranked] =
    val scored = entries.map(entry => Ranking.scored(entry, settings, now))
    @tailrec def loop(
        pool: Vector[Ranking.Ranked],
        newestFirst: List[ManagerKindDefinition.JobType.Wire],
        gathered: Int,
        done: Vector[Ranking.Ranked]
    ): Vector[Ranking.Ranked] =
      if pool.isEmpty then done
      else
        val picked = Ranking.pick(pool, newestFirst, gathered, settings)
        loop(
          pool = pool.filterNot(_.entry.item == picked.entry.item),
          newestFirst = picked.entry.job.wire :: newestFirst,
          gathered = gathered + (if picked.entry.gathering == Ranking.Gathering.Gathering then 1 else 0),
          done = done :+ picked
        )
    loop(pool = scored, newestFirst = recent.toList, gathered = Ranking.Slots.counted(gathering), done = Vector.empty)

object Ranking:
  type Level = Level.T
  object Level extends Newtype[Int, Pure]:
    def none: Level = Level(0)
    def pinBoost: Level = Level(1000)
    private[scheduler] def counted(level: Level): Int = unwrap(level)
    private[scheduler] def of(count: Int): Level = carry(count)

  type Hours = Hours.T
  object Hours extends Newtype[Int, Pure]:
    private[scheduler] def minutes(hours: Hours): Long = unwrap(hours).toLong * 60L

  type Permille = Permille.T
  type Fraction = Fraction.T
  object Fraction extends Newtype[Double, Pure]:
    private[Ranking] def thousandths(fraction: Fraction): Int =
      (unwrap(fraction).max(0.0).min(1.0) * 1000.0).round.toInt

  object Permille extends Newtype[Int, Pure]:
    def of(fraction: Fraction): Permille = carry(Fraction.thousandths(fraction))
    private[scheduler] def window(share: Permille): Option[Int] =
      Option.when(unwrap(share) > 0)((1000 + unwrap(share).min(1000) - 1) / unwrap(share).min(1000))

  type Slots = Slots.T
  object Slots extends Newtype[Int, Pure]:
    def none: Slots = Slots(0)
    private[scheduler] def counted(slots: Slots): Int = unwrap(slots).max(0)
    private[scheduler] def of(count: Int): Slots = carry(count)

  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Pure]:
    private[scheduler] def of(minutes: Long): Minutes = carry(minutes.max(0L))
    private[scheduler] def counted(minutes: Minutes): Long = unwrap(minutes)

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    private[scheduler] def entries(spec: Spec): Vector[(String, String)] =
      unwrap(spec)
        .split(",")
        .toVector
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(entry =>
          entry.split("=", 2) match
            case Array(key, value) => key.trim -> value.trim
            case _                 => entry -> ""
        )
    private[scheduler] def of(raw: String): Spec = carry(raw)

  enum Pin derives CanEqual:
    case Pinned, Unpinned

  enum Gathering derives CanEqual:
    case Gathering, Gathered

  enum Strategy(val wire: Strategy.Wire) derives CanEqual:
    case TypeBalanced extends Strategy(Strategy.Wire("type-balanced"))
    case GoalFirst extends Strategy(Strategy.Wire("goal-first"))

  object Strategy:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Strategy] = values.find(_.wire == wire)

  final case class Entry(
      item: Manager.Item.Id,
      goal: Option[Goal.Slug],
      goalPriority: Level,
      goalCreated: Option[Manager.Time],
      pin: Pin,
      job: ManagerKindDefinition.JobType,
      itemPriority: Manager.Item.Priority,
      waitingSince: Manager.Time,
      gathering: Gathering
  ) derives CanEqual

  final case class Settings(
      strategy: Strategy,
      agingHours: Hours,
      maxWaitHours: Hours,
      minShare: Permille,
      gatheringSlots: Slots,
      priorities: Map[ManagerKindDefinition.JobType.Wire, ManagerKindDefinition.JobType.Priority],
      weights: Map[ManagerKindDefinition.JobType.Wire, ManagerKindDefinition.JobType.Weight]
  ) derives CanEqual

  enum Reason derives CanEqual:
    case Overdue(waited: Minutes)
    case Share(job: ManagerKindDefinition.JobType.Wire, window: Slots)
    case Gathering
    case Chosen(strategy: Strategy)
    case Unweighted

  final case class Ranked(entry: Entry, waited: Minutes, aging: Level, effective: Level, reason: Reason)
      derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case UnknownJob(job: ManagerKindDefinition.JobType.Wire, known: Vector[ManagerKindDefinition.JobType.Wire])
    case Malformed(spec: Spec)

    def outcome: Outcome = Outcome.Usage

  def priorities(
      spec: Spec,
      known: Vector[ManagerKindDefinition.JobType]
  ): Either[Problems, Map[ManagerKindDefinition.JobType.Wire, ManagerKindDefinition.JobType.Priority]] =
    overrides(spec, known)(ManagerKindDefinition.JobType.Priority.lift.carried(_))

  def weights(
      spec: Spec,
      known: Vector[ManagerKindDefinition.JobType]
  ): Either[Problems, Map[ManagerKindDefinition.JobType.Wire, ManagerKindDefinition.JobType.Weight]] =
    overrides(spec, known)(ManagerKindDefinition.JobType.Weight.lift.carried(_))

  private def overrides[A](spec: Spec, known: Vector[ManagerKindDefinition.JobType])(
      make: Level -> A
  ): Either[Problems, Map[ManagerKindDefinition.JobType.Wire, A]] =
    val wires = known.map(_.wire)
    Spec
      .entries(spec)
      .foldLeft[Either[Problems, Map[ManagerKindDefinition.JobType.Wire, A]]](Right(Map.empty))((done, entry) =>
        done.flatMap { kept =>
          val (key, value) = entry
          val wire = Words.wire(key)
          (wires.contains(wire), value.toIntOption) match
            case (false, _)          => Left(NonEmptyVector.one(Refused.UnknownJob(wire, wires)))
            case (true, None)        => Left(NonEmptyVector.one(Refused.Malformed(spec)))
            case (true, Some(level)) => Right(kept.updated(wire, make(Level.of(level))))
        }
      )

  private def scored(entry: Entry, settings: Settings, now: Manager.Time): Ranked =
    val waited = Minutes.of(Times.minutes(from = entry.waitingSince, to = now))
    val minutes = Minutes.counted(waited)
    val per = Hours.minutes(settings.agingHours)
    val aging = if per <= 0L then 0 else (minutes / per).min(Int.MaxValue.toLong).toInt
    val pinned = entry.pin match
      case Pin.Pinned   => Level.counted(Level.pinBoost)
      case Pin.Unpinned => 0
    Ranked(
      entry = entry,
      waited = waited,
      aging = Level.of(aging),
      effective = Level.of(Level.counted(entry.goalPriority) + pinned + aging),
      reason = Reason.Unweighted
    )

  private def overdue(ranked: Ranked, settings: Settings): Boolean =
    val limit = Hours.minutes(settings.maxWaitHours)
    limit > 0L && Minutes.counted(ranked.waited) >= limit

  private def priority(job: ManagerKindDefinition.JobType, settings: Settings): Int =
    Levels.priority(settings.priorities.getOrElse(job.wire, job.priority))

  private def weight(job: ManagerKindDefinition.JobType, settings: Settings): Int =
    Levels.weight(settings.weights.getOrElse(job.wire, job.weight)).max(0)

  private def goalKey(settings: Settings): Ordering[Ranked] =
    Ordering
      .by[Ranked, (Int, Long, String, Int, Int, Long)](ranked =>
        (
          -Level.counted(ranked.effective),
          ranked.entry.goalCreated.fold(Long.MaxValue)(Times.millis),
          ranked.entry.goal.fold("￿")(Words.slug),
          -priority(ranked.entry.job, settings),
          -Levels.item(ranked.entry.itemPriority),
          -Minutes.counted(ranked.waited)
        )
      )
      .orElseBy(ranked => Levels.id(ranked.entry.item))

  private def pick(
      pool: Vector[Ranked],
      newestFirst: List[ManagerKindDefinition.JobType.Wire],
      gathered: Int,
      settings: Settings
  ): Ranked =
    val first = goalKey(settings)
    val late = pool.filter(overdue(_, settings))
    val window = Permille.window(settings.minShare)
    val jobs = pool.map(_.entry.job).distinctBy(_.wire)
    val starved = window.toVector.flatMap(size =>
      jobs
        .filter(job => newestFirst.size >= size && !newestFirst.take(size).contains(job.wire))
        .sortBy(job => (-priority(job, settings), Words.job(job.wire)))
        .take(1)
        .map(job => (job, size))
    )
    val gatherers = pool.filter(_.entry.gathering == Gathering.Gathering)
    if late.nonEmpty then
      val chosen = late.max(using
        Ordering
          .by[Ranked, Long](ranked => Minutes.counted(ranked.waited))
          .orElseBy(ranked => -Levels.id(ranked.entry.item))
      )
      chosen.withReason(Reason.Overdue(chosen.waited))
    else if starved.nonEmpty then
      val (job, size) = starved.head
      pool.filter(_.entry.job.wire == job.wire).min(using first).withReason(Reason.Share(job.wire, Slots.of(size)))
    else if Slots.counted(settings.gatheringSlots) > gathered && gatherers.nonEmpty then
      strategy(gatherers, newestFirst, settings).fold(gatherers.min(using first))(_._1).withReason(Reason.Gathering)
    else
      strategy(pool, newestFirst, settings)
        .fold(pool.min(using first).withReason(Reason.Unweighted))((chosen, reason) => chosen.withReason(reason))

  private def strategy(
      pool: Vector[Ranked],
      newestFirst: List[ManagerKindDefinition.JobType.Wire],
      settings: Settings
  ): Option[(Ranked, Reason)] =
    val first = goalKey(settings)
    settings.strategy match
      case Strategy.GoalFirst    => Some(pool.min(using first) -> Reason.Chosen(Strategy.GoalFirst))
      case Strategy.TypeBalanced =>
        val started = newestFirst.groupMapReduce(identity)(_ => 1L)(_ + _)
        pool
          .map(_.entry.job)
          .distinctBy(_.wire)
          .filter(weight(_, settings) > 0)
          .minOption(using
            Ordering
              .fromLessThan[ManagerKindDefinition.JobType]((one, other) =>
                val left = (started.getOrElse(one.wire, 0L) + 1L) * weight(other, settings)
                val right = (started.getOrElse(other.wire, 0L) + 1L) * weight(one, settings)
                left < right || left == right && (
                  priority(one, settings) > priority(other, settings) ||
                    priority(one, settings) == priority(other, settings) &&
                    Words.job(one.wire) < Words.job(other.wire)
                )
              )
          )
          .map(job =>
            pool.filter(_.entry.job.wire == job.wire).min(using first) -> Reason.Chosen(Strategy.TypeBalanced)
          )

  extension (ranked: Ranked)
    private def withReason(reason: Reason): Ranked =
      Ranked(ranked.entry, ranked.waited, aging = ranked.aging, effective = ranked.effective, reason = reason)

  private object Times extends Newtype[Instant, Pure]:
    private[Ranking] def minutes(from: Manager.Time, to: Manager.Time): Long =
      Duration.between(unwrap(lift.carried(from)), unwrap(lift.carried(to))).toMinutes
    private[Ranking] def millis(time: Manager.Time): Long = unwrap(lift.carried(time)).toEpochMilli

  private object Words extends Newtype[String, Pure]:
    private[Ranking] def wire(raw: String): ManagerKindDefinition.JobType.Wire =
      ManagerKindDefinition.JobType.Wire.lift.carried(carry(raw))
    private[Ranking] def job(wire: ManagerKindDefinition.JobType.Wire): String = unwrap(lift.carried(wire))
    private[Ranking] def slug(goal: Goal.Slug): String = unwrap(lift.carried(goal))

  private object Levels extends Newtype[Int, Pure]:
    private[Ranking] def priority(level: ManagerKindDefinition.JobType.Priority): Int = unwrap(lift.carried(level))
    private[Ranking] def weight(level: ManagerKindDefinition.JobType.Weight): Int = unwrap(lift.carried(level))
    private[Ranking] def item(level: Manager.Item.Priority): Int = unwrap(lift.carried(level))
    private[Ranking] def id(item: Manager.Item.Id): Long = Ids.of(item)

  private object Ids extends Newtype[Long, Pure]:
    private[Ranking] def of(item: Manager.Item.Id): Long = unwrap(lift.carried(item))
