package com.histmersion
package domain.library.managers

import domain.automation.managers.Manager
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
