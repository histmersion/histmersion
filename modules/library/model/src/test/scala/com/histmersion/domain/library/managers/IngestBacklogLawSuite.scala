package com.histmersion
package domain.library.managers

import domain.automation.managers.Manager
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Duration, Instant}

import scala.annotation.tailrec

final class IngestBacklogLawSuite extends FunSuite:
  import IngestBacklogLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("law: a sweep may ingest what is left of both allowances after the backlog drains under them first"):
    holds(
      Prop.forAll(Gen.choose(-3, 30), Gen.option(Gen.choose(-3, 60)), Gen.choose(-3, 30), Gen.choose(-3, 90)) {
        (own, shared, ownBacklog, allBacklog) =>
          val allowance = Raw.number(
            IngestBacklog.sweepAllowance(
              own = Raw.count(own),
              shared = shared.map(Raw.count),
              ownBacklog = Raw.count(ownBacklog),
              allBacklog = Raw.count(allBacklog)
            )
          )
          val mine = own - ownBacklog.max(0)
          val all = shared.fold(Int.MaxValue)(_ - allBacklog.max(0))
          allowance == mine.min(all).max(0)
      }
    )

  test("law: the drain takes due entries by priority then age, within each watcher's, the shared and the tick's caps"):
    holds(Prop.forAll(worlds) { world =>
      val drained = IngestBacklog.drain(world.entries, world.ownLeft, world.shared, now, world.most)
      val due = world.entries.filter(_.notBefore.forall(at => summon[Ordering[Manager.Time]].lteq(at, now)))
      val perManager = drained.groupBy(_.manager).view.mapValues(_.size).toMap
      drained.forall(due.contains) &&
      drained.size <= Raw.number(world.most).max(0) &&
      world.shared.forall(cap => drained.size <= Raw.number(cap).max(0)) &&
      perManager.forall((manager, taken) => world.ownLeft.get(manager).exists(left => taken <= Raw.number(left))) &&
      drained == drained.sorted(using IngestBacklog.Entry.drained) &&
      drained == greedy(world)
    })

  test("law: a watcher with no allowance left (paused, auto-ingest off) drains nothing"):
    holds(Prop.forAll(worlds) { world =>
      val paused = world.ownLeft.keySet.headOption
      val ownLeft = paused.fold(world.ownLeft)(world.ownLeft.removed)
      IngestBacklog
        .drain(world.entries, ownLeft, world.shared, now, world.most)
        .forall(entry => !paused.contains(entry.manager))
    })

object IngestBacklogLawSuite:
  final case class World(
      entries: Vector[IngestBacklog.Entry],
      ownLeft: Map[Manager.Id, IngestBacklog.Count],
      shared: Option[IngestBacklog.Count],
      most: IngestBacklog.Count
  )

  def now: Manager.Time = Raw.time(Instant.parse("2026-12-20T12:00:00Z"))

  private def watchers: Vector[Manager.Id] = Vector(Manager.Id("watch:a"), Manager.Id("watch:b"), Manager.Id("watch:c"))

  def worlds: Gen[World] =
    for
      size <- Gen.choose(0, 12)
      entries <- Gen.sequence[Vector[IngestBacklog.Entry], IngestBacklog.Entry](
        (1 to size).map(index =>
          for
            watcher <- Gen.oneOf(watchers)
            priority <- Gen.choose(0, 3)
            offset <- Gen.option(Gen.choose(-3, 3))
          yield IngestBacklog.Entry(
            Raw.item(index.toLong),
            watcher,
            Raw.priority(priority),
            offset.map(hours => Raw.time(Instant.parse("2026-12-20T12:00:00Z").plus(Duration.ofHours(hours.toLong))))
          )
        )
      )
      lefts <- Gen
        .sequence[Vector[Option[(Manager.Id, IngestBacklog.Count)]], Option[(Manager.Id, IngestBacklog.Count)]](
          watchers.map(watcher => Gen.option(Gen.choose(-1, 4).map(left => watcher -> Raw.count(left))))
        )
      shared <- Gen.option(Gen.choose(-1, 6).map(Raw.count))
      most <- Gen.choose(-1, 8).map(Raw.count)
    yield World(entries, lefts.flatten.toMap, shared, most)

  def greedy(world: World): Vector[IngestBacklog.Entry] =
    val ordered = world.entries
      .filter(_.notBefore.forall(at => summon[Ordering[Manager.Time]].lteq(at, now)))
      .sorted(using IngestBacklog.Entry.drained)
    @tailrec def take(
        rest: List[IngestBacklog.Entry],
        taken: Vector[IngestBacklog.Entry],
        left: Map[Manager.Id, Int],
        shared: Option[Int]
    ): Vector[IngestBacklog.Entry] = rest match
      case Nil           => taken
      case entry :: tail =>
        val mine = left.getOrElse(entry.manager, 0)
        if taken.size >= Raw.number(world.most).max(0) || mine <= 0 || shared.exists(_ <= 0) then
          take(tail, taken, left, shared)
        else take(tail, taken :+ entry, left.updated(entry.manager, mine - 1), shared.map(_ - 1))
    take(ordered.toList, Vector.empty, world.ownLeft.view.mapValues(Raw.number).toMap, world.shared.map(Raw.number))

  object Raw extends Newtype[Int, Pure]:
    def count(value: Int): IngestBacklog.Count = IngestBacklog.Count.lift.carried(carry(value))
    def number(count: IngestBacklog.Count): Int = unwrap(lift.carried(count))
    def priority(value: Int): Manager.Item.Priority = Manager.Item.Priority.lift.carried(carry(value))
    def item(value: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(Longs.of(value))
    def time(instant: Instant): Manager.Time = Manager.Time.lift.carried(Instants.of(instant))

  object Longs extends Newtype[Long, Pure]:
    def of(raw: Long): Longs.T = carry(raw)

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)
