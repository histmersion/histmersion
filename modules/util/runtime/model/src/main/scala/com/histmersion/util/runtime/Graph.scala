package com.histmersion
package util.runtime

import domain.kernel.problem.{Outcome as KernelOutcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.util.control.NonFatal

final class Graph[C, L] private (initial: C, clock: Clock):
  import Graph.*

  private val state = AtomicReference(State[C](Generation.Number.first, initial, Map.empty, Phase.Open))
  private val slots: AtomicReference[Vector[Slot[C, L, ?]]] = AtomicReference(Vector.empty)
  private val changing = ReentrantLock()
  private val configs = AtomicReference(Map(Generation.Number.first -> initial))
  private val queued = AtomicReference(Map.empty[Ticket, Pending])
  private val receipts = AtomicReference(Receipt.first)
  private val settling = ReentrantLock()
  private val unpinned = settling.newCondition()

  def generation: Generation.Number = state.get().current

  def config(using pinned: Hot.Pinned): C =
    configs.get().getOrElse(pinned.generation, throw IllegalStateException(s"generation ${pinned.generation} retired"))

  def node[A](
      name: Plan.Name,
      dependencies: Vector[Hot[?]],
      keys: Vector[Plan.Key],
      publish: Hot.Publish[A] = Hot.Publish.nothing[A]
  )(build: Hot.Build[C, L, A])(using release: Hot.Release[A], lent: L^): Either[Problems, Hot[A]] =
    changing.lock()
    try
      val hot = Hot[A](name, dependencies.map(_.name), keys, release, publish)
      val slot = Slot(hot, build)
      for
        _ <- opened
        _ <- Plan((slots.get() :+ slot).map(_.node)).order.map(_ => ())
        current = state.get()
        next = Generation.Number.after(current.current)
        _ <- built(Vector(slot), Rebuilding(current.config, Set.empty, current = current.current, next = next))
      yield
        val _ = slots.updateAndGet(_ :+ slot)
        published(next, current.config)
        hot
    finally changing.unlock()

  def reload(config: C, changed: Set[Plan.Key], drain: Duration)(using lent: L^): Either[Problems, Reload] =
    changing.lock()
    try
      val all = slots.get()
      for
        _ <- opened
        order <- Plan(all.map(_.node)).plan(changed)
        rebuilt = order.flatMap(name => all.find(_.node.name == name))
        current = state.get().current
        next = Generation.Number.after(current)
        _ <- built(rebuilt, Rebuilding(config, changed, current = current, next = next))
      yield
        published(next, config)
        val notes = pinned(rebuilt.flatMap(_.hot.published(next).left.toOption.toVector.flatMap(_.toVector)))
        Reload(generation = next, rebuilt = order, draining = drained(clock.instant().plus(drain)), notes = notes)
    finally changing.unlock()

  def draining: Vector[Hot.Draining] =
    slots.get().foreach(_.hot.settle())
    slots.get().flatMap(_.hot.draining)

  def pinned[Captures^, B](work: (Hot.Pinned ?-> B)^{Captures}): B =
    val held = pin()
    try work(using Hot.Pinned(held))
    finally unpin(held)

  def retain(ticket: Ticket): Either[Problems, Receipt] =
    opened.flatMap { _ =>
      val held = Pending(pin(), receipts.getAndUpdate(Receipt.next))
      val before = queued.getAndUpdate(_.updated(ticket, held))
      before.get(ticket).foreach(previous => unpin(previous.generation, Sweeping.Later))
      val result = opened.map(_ => held.receipt)
      if result.isLeft then
        taken(ticket, Some(held.receipt)).foreach(pending => unpin(pending.generation, Sweeping.Later))
      result
    }

  def retained[Captures^, B](ticket: Ticket)(work: (Hot.Pinned ?-> B)^{Captures}): B =
    taken(ticket, None) match
      case None          => pinned(work)
      case Some(pending) =>
        try work(using Hot.Pinned(pending.generation))
        finally unpin(pending.generation)

  def forget(ticket: Ticket): Unit = forgotten(ticket, None)

  def forget(ticket: Ticket, receipt: Receipt): Unit = forgotten(ticket, Some(receipt))

  private def forgotten(ticket: Ticket, receipt: Option[Receipt]): Unit =
    taken(ticket, receipt).foreach(pending => unpin(pending.generation))
    sweep()

  private def taken(ticket: Ticket, receipt: Option[Receipt]): Option[Pending] =
    queued
      .getAndUpdate { current =>
        if current.get(ticket).exists(pending => receipt.forall(_ == pending.receipt)) then current.removed(ticket)
        else current
      }
      .get(ticket)
      .filter(pending => receipt.forall(_ == pending.receipt))

  def forgetQueued(): Unit =
    queued.getAndSet(Map.empty).values.foreach(pending => unpin(pending.generation))

  def close(): Unit =
    changing.lock()
    try
      val _ = state.updateAndGet(current => State(current.current, current.config, current.pins, Phase.Closed))
      forgetQueued()
      slots.get().foreach(_.hot.closeAll())
    finally changing.unlock()

  private def opened: Either[Problems, Unit] =
    state.get().phase match
      case Phase.Open   => Right(())
      case Phase.Closed => Left(NonEmptyVector.one(Problem.Closed))

  private def built(order: Vector[Slot[C, L, ?]], rebuilding: Rebuilding[C])(using L^): Either[Problems, Unit] =
    val outcome =
      try buildAll(order.toList, rebuilding)
      catch
        case NonFatal(failure) =>
          order.foreach(_.hot.unstage(rebuilding.next))
          throw failure
    if outcome.isLeft then order.foreach(_.hot.unstage(rebuilding.next))
    outcome

  @tailrec private def buildAll(order: List[Slot[C, L, ?]], rebuilding: Rebuilding[C])(using
      L^
  ): Either[Problems, Unit] =
    order match
      case Nil          => Right(())
      case slot :: rest =>
        slot.rebuild(rebuilding) match
          case Left(problems) => Left(problems)
          case Right(())      => buildAll(rest, rebuilding)

  private def published(next: Generation.Number, config: C): Unit =
    val _ = configs.updateAndGet(_.updated(next, config))
    val _ = state.updateAndGet(current => State(next, config, current.pins, current.phase))
    sweep()

  @tailrec private def drained(deadline: Instant): Vector[Hot.Draining] =
    val busy = draining
    val left = Duration.between(clock.instant(), deadline)
    if busy.isEmpty || left.isNegative || left.isZero then busy
    else
      settling.lock()
      try
        val _ = unpinned.await(left.toNanos.min(pollNanos), TimeUnit.NANOSECONDS)
      finally settling.unlock()
      drained(deadline)

  @tailrec private def pin(): Generation.Number =
    val current = state.get()
    val pins = current.pins.updated(current.current, current.pins.getOrElse(current.current, 0) + 1)
    if state.compareAndSet(current, State(current.current, current.config, pins, current.phase)) then current.current
    else pin()

  private def unpin(held: Generation.Number): Unit = unpin(held, Sweeping.Now)

  @tailrec private def unpin(held: Generation.Number, sweeping: Sweeping): Unit =
    val current = state.get()
    val left = current.pins.getOrElse(held, 1) - 1
    val pins = if left > 0 then current.pins.updated(held, left) else current.pins.removed(held)
    if state.compareAndSet(current, State(current.current, current.config, pins, current.phase)) then
      if sweeping == Sweeping.Now then sweep()
      settling.lock()
      try unpinned.signalAll()
      finally settling.unlock()
    else unpin(held, sweeping)

  private def sweep(): Unit =
    val current = state.get()
    val live = current.pins.keySet + current.current
    slots.get().foreach(_.hot.sweep(live = live, current = current.current))
    val _ = configs.updateAndGet(_.filter((generation, _) => live.contains(generation)))

object Graph:
  type Ticket = Ticket.T
  object Ticket extends Newtype[UUID, Pure]

  type Receipt = Receipt.T
  object Receipt extends Newtype[BigInt, Pure]:
    private[Graph] def first: Receipt = carry(BigInt(1))
    private[Graph] def next(receipt: Receipt): Receipt = carry(unwrap(receipt) + 1)

  final private case class Pending(generation: Generation.Number, receipt: Receipt)

  private enum Sweeping derives CanEqual:
    case Now, Later

  def apply[C, L](initial: C, clock: Clock): Graph[C, L] = new Graph(initial, clock)

  final class Unlent private ()

  object Unlent:
    given Unlent = Unlent()

  private def pollNanos: Long = TimeUnit.MILLISECONDS.toNanos(20L)

  final case class Reload(
      generation: Generation.Number,
      rebuilt: Vector[Plan.Name],
      draining: Vector[Hot.Draining],
      notes: Vector[KernelProblem]
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Closed

    def outcome: KernelOutcome = this match
      case Closed => KernelOutcome.Unavailable

  final private case class State[C](
      current: Generation.Number,
      config: C,
      pins: Map[Generation.Number, Int],
      phase: Phase
  )

  private enum Phase derives CanEqual:
    case Open, Closed

  final private case class Rebuilding[C](
      config: C,
      changed: Set[Plan.Key],
      current: Generation.Number,
      next: Generation.Number
  )

  final private class Slot[C, L, A](val hot: Hot[A], build: Hot.Build[C, L, A]):
    def node: Plan.Node = Plan.Node(hot.name, hot.dependencies, hot.keys)

    def rebuild(rebuilding: Rebuilding[C])(using lent: L^): Either[Problems, Unit] =
      val building = Hot.Building(
        config = rebuilding.config,
        previous = hot.held(rebuilding.current),
        changed = hot.concerning(rebuilding.changed),
        generation = rebuilding.next,
        of = hot
      )
      build(building)(using lent).map(value => hot.stage(rebuilding.next, value))
