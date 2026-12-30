package com.histmersion
package domain.library.managers

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{Candidate, Work, Worklist}
import domain.library.verified.backlog.BacklogCaps
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

object IngestBacklog:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def left(perDay: Manager.Config.Count, spent: Count): Count =
      of(Manager.Config.Count.counted(perDay) - counted(spent))
    def positive(count: Count): Option[Count] = Option.when(unwrap(count) > 0)(count)
    def counting[A](values: Vector[A]): Count = carry(values.size)
    private[managers] def counted(count: Count): BigInt = BigInt(unwrap(count))
    private[managers] def of(count: BigInt): Count = carry(count.max(BigInt(0)).min(BigInt(Int.MaxValue)).toInt)
    private[managers] def number(count: Count): Int = unwrap(count).max(0)

  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[managers] def of(days: Int): Days = carry(days)

  final case class Lane(backlog: Count, perDay: Count, leftToday: Count) derives CanEqual

  final case class Outlook(waiting: Count, days: Option[Days]) derives CanEqual

  def daysToDrain(lanes: Vector[Lane], sharedPerDay: Option[Count], sharedLeftToday: Option[Count]): Option[Days] =
    @tailrec def day(left: Vector[Int], index: Int): Option[Days] =
      if left.forall(_ <= 0) then Some(Days.of((index - 1).max(0)))
      else
        val caps = lanes.map(lane => Count.number(if index == 0 then lane.leftToday else lane.perDay))
        val shared = (if index == 0 then sharedLeftToday.orElse(sharedPerDay) else sharedPerDay).map(Count.number)
        val next = drained(left = left, caps = caps, room = shared.getOrElse(Int.MaxValue))
        if index > 0 && next == left then None else day(next, index + 1)
    val start = lanes.map(lane => Count.number(lane.backlog))
    if start.forall(_ == 0) then Some(Days.of(0)) else day(start, 0)

  private def drained(left: Vector[Int], caps: Vector[Int], room: Int): Vector[Int] =
    @tailrec def take(order: List[Int], current: Vector[Int], free: Int): Vector[Int] = order match
      case Nil          => current
      case lane :: rest =>
        val taken = current(lane).min(caps(lane)).min(free)
        if taken <= 0 then take(rest, current, free)
        else take(rest, current.updated(lane, current(lane) - taken), free - taken)
    take(left.indices.sortBy(lane => -left(lane)).toList, left, room)

  type Why = Why.T
  object Why extends Newtype[String, Pure]

  type FoundBy = FoundBy.T
  object FoundBy extends Newtype[String, Pure]

  final case class Parked(
      doi: Work.Doi,
      title: Work.Title,
      year: Option[Year],
      authors: Vector[Work.Author],
      venue: Option[Work.Venue],
      goals: Vector[Goal.Slug],
      why: Why,
      foundBy: Option[FoundBy],
      acquireText: Option[Worklist.Text]
  ) derives CanEqual

  final case class Settings(
      drainPerTick: Count,
      autoIngestPerDay: Manager.Config.Count,
      retries: Manager.Retries
  ) derives CanEqual

  trait States:
    def read(state: Manager.Item.State): Either[Problems, Parked]
    def written(state: Manager.Item.State, parked: Parked): Manager.Item.State

  enum Drained derives CanEqual:
    case Ingested(citekey: Citekey)
    case Known(citekey: Citekey)
    case Queued(item: Worklist.Id)
    case Retried
    case Lost

  final case class Entry(
      id: Manager.Item.Id,
      manager: Manager.Id,
      priority: Manager.Item.Priority,
      notBefore: Option[Manager.Time]
  ) derives CanEqual

  object Entry:
    def drained: Ordering[Entry] =
      Ordering.by[Entry, (Manager.Item.Priority, Manager.Item.Id)](entry => (entry.priority, entry.id))(using
        Ordering.Tuple2(using summon[Ordering[Manager.Item.Priority]].reverse, summon[Ordering[Manager.Item.Id]])
      )

  def sweepAllowance(own: Count, shared: Option[Count], ownBacklog: Count, allBacklog: Count): Count =
    Count.of(
      BacklogCaps.sweepAllowance(
        own = Count.counted(own),
        ownBacklog = Count.counted(ownBacklog),
        shared = shared.nonEmpty,
        sharedAllowance = shared.fold(BigInt(0))(Count.counted),
        allBacklog = Count.counted(allBacklog)
      )
    )

  def drain(
      entries: Vector[Entry],
      ownLeft: Map[Manager.Id, Count],
      shared: Option[Count],
      now: Manager.Time,
      most: Count
  ): Vector[Entry] =
    val due = entries
      .filter(_.notBefore.forall(at => summon[Ordering[Manager.Time]].lteq(at, now)))
      .sorted(using Entry.drained)
      .toList
    @tailrec def take(
        rest: List[Entry],
        taken: Vector[Entry],
        left: Map[Manager.Id, BigInt],
        sharedLeft: BigInt
    ): Vector[Entry] = rest match
      case Nil           => taken
      case entry :: tail =>
        val mine = left.getOrElse(entry.manager, BigInt(0))
        if BacklogCaps.admits(
            taken = BigInt(taken.size),
            most = Count.counted(most),
            ownLeft = mine,
            shared = shared.nonEmpty,
            sharedLeft = sharedLeft
          )
        then take(tail, taken :+ entry, left.updated(entry.manager, mine - 1), sharedLeft - 1)
        else take(tail, taken, left, sharedLeft)
    take(due, Vector.empty, ownLeft.view.mapValues(Count.counted).toMap, shared.fold(BigInt(0))(Count.counted))

  object Repair:
    enum Mode derives CanEqual:
      case DryRun, Apply

    type By = By.T
    object By extends Newtype[String, Pure]:
      def person: By = By("person")
      def named(asked: Option[By]): By = asked.map(by => unwrap(by).trim).filter(_.nonEmpty).fold(person)(carry)

    enum Standing derives CanEqual:
      case Ingesting, Manual, Gone

    object Standing:
      def of(watcher: Option[Manager]): Standing = watcher match
        case None => Gone
        case Some(found)
            if found.state != Manager.State.Stopped &&
              found.config.autoIngest.contains(Manager.Config.Flag(literal = true)) =>
          Ingesting
        case Some(_) => Manual

    enum Kept derives CanEqual:
      case NoLegalCopyKnown
      case WatcherGone(watcher: Manager.Id)
      case WatcherManual(watcher: Manager.Id)
      case SettledBefore(entry: Manager.Item.Id)

    enum Action derives CanEqual:
      case Move(entry: Option[Manager.Item.Id])
      case Remove(citekey: Citekey)
      case Keep(why: Kept)

    final case class Facts(
        access: Candidate.OpenAccess,
        watcher: Manager.Id,
        standing: Standing,
        inCorpus: Option[Citekey]
    ) derives CanEqual

    def action(facts: Facts): Action =
      if facts.access == Candidate.OpenAccess.Closed then Action.Keep(Kept.NoLegalCopyKnown)
      else
        (facts.inCorpus, facts.standing) match
          case (Some(citekey), _)         => Action.Remove(citekey)
          case (None, Standing.Gone)      => Action.Keep(Kept.WatcherGone(facts.watcher))
          case (None, Standing.Manual)    => Action.Keep(Kept.WatcherManual(facts.watcher))
          case (None, Standing.Ingesting) => Action.Move(None)

    final case class Row(
        item: Worklist.Id,
        doi: Work.Doi,
        goal: Option[Goal.Slug],
        watcher: Manager.Id,
        action: Action
    ) derives CanEqual

    final case class Report(mode: Mode, rows: Vector[Row], untouched: Count, backlog: Count) derives CanEqual:
      def moved: Count = Count.counting(rows.filter(row => Report.moving(row.action)))
      def removed: Count = Count.counting(rows.filter(row => Report.removing(row.action)))
      def kept: Count = Count.counting(rows.filter(row => Report.keeping(row.action)))

    object Report:
      private def moving(action: Action): Boolean = action match
        case Action.Move(_)                    => true
        case Action.Remove(_) | Action.Keep(_) => false
      private def removing(action: Action): Boolean = action match
        case Action.Remove(_)                => true
        case Action.Move(_) | Action.Keep(_) => false
      private def keeping(action: Action): Boolean = action match
        case Action.Keep(_)                    => true
        case Action.Move(_) | Action.Remove(_) => false
