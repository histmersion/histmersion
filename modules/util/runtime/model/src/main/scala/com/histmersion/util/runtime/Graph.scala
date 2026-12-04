package com.histmersion.util.runtime

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import scala.annotation.tailrec
import scala.util.control.NonFatal

final class Graph[C] private (initial: C):
  import Graph.*

  private val state = AtomicReference(State[C](Generation.Number.first, initial, Map.empty, Phase.Open))
  private val slots = AtomicReference(Vector.empty[Slot[C, ?]])
  private val changing = ReentrantLock()
  private val configs = AtomicReference(Map(Generation.Number.first -> initial))

  def generation: Generation.Number = state.get().current

  def config(using pinned: Hot.Pinned): C =
    configs.get().getOrElse(pinned.generation, throw IllegalStateException(s"generation ${pinned.generation} retired"))

  def node[A](name: Plan.Name, dependencies: Vector[Hot[?]], keys: Vector[Plan.Key])(
      build: Hot.Build[C, A]
  )(using release: Hot.Release[A]): Either[Problems, Hot[A]] =
    changing.lock()
    try
      val hot = Hot[A](name, dependencies.map(_.name), keys, release)
      val slot = Slot(hot, build)
      for
        _ <- opened
        _ <- Plan((slots.get() :+ slot).map(_.node)).order
        current = state.get()
        next = Generation.Number.after(current.current)
        _ <- built(Vector(slot), current.config, next)
      yield
        val _ = slots.updateAndGet(_ :+ slot)
        published(next, current.config)
        hot
    finally changing.unlock()

  def reload(config: C, changed: Set[Plan.Key]): Either[Problems, Generation.Number] =
    changing.lock()
    try
      val all = slots.get()
      for
        _ <- opened
        order <- Plan(all.map(_.node)).plan(changed)
        next = Generation.Number.after(state.get().current)
        _ <- built(order.flatMap(name => all.find(_.node.name == name)), config, next)
      yield
        published(next, config)
        next
    finally changing.unlock()

  def pinned[B](work: Hot.Pinned ?-> B): B =
    val held = pin()
    try work(using Hot.Pinned(held))
    finally unpin(held)

  def close(): Unit =
    changing.lock()
    try
      val _ = state.updateAndGet(current => State(current.current, current.config, current.pins, Phase.Closed))
      slots.get().foreach(_.hot.closeAll())
    finally changing.unlock()

  private def opened: Either[Problems, Unit] =
    state.get().phase match
      case Phase.Open   => Right(())
      case Phase.Closed => Left(NonEmptyVector.one(Problem.Closed))

  private def built(order: Vector[Slot[C, ?]], config: C, next: Generation.Number): Either[Problems, Unit] =
    val outcome =
      try buildAll(order.toList, config, next)
      catch
        case NonFatal(failure) =>
          order.foreach(_.hot.unstage(next))
          throw failure
    if outcome.isLeft then order.foreach(_.hot.unstage(next))
    outcome

  @tailrec private def buildAll(order: List[Slot[C, ?]], config: C, next: Generation.Number): Either[Problems, Unit] =
    order match
      case Nil          => Right(())
      case slot :: rest =>
        slot.rebuild(config, next) match
          case Left(problems) => Left(problems)
          case Right(())      => buildAll(rest, config, next)

  private def published(next: Generation.Number, config: C): Unit =
    val _ = configs.updateAndGet(_.updated(next, config))
    val _ = state.updateAndGet(current => State(next, config, current.pins, current.phase))
    sweep()

  @tailrec private def pin(): Generation.Number =
    val current = state.get()
    val pins = current.pins.updated(current.current, current.pins.getOrElse(current.current, 0) + 1)
    if state.compareAndSet(current, State(current.current, current.config, pins, current.phase)) then current.current
    else pin()

  @tailrec private def unpin(held: Generation.Number): Unit =
    val current = state.get()
    val left = current.pins.getOrElse(held, 1) - 1
    val pins = if left > 0 then current.pins.updated(held, left) else current.pins.removed(held)
    if state.compareAndSet(current, State(current.current, current.config, pins, current.phase)) then sweep()
    else unpin(held)

  private def sweep(): Unit =
    val current = state.get()
    val live = current.pins.keySet + current.current
    slots.get().foreach(_.hot.sweep(live = live, current = current.current))
    val _ = configs.updateAndGet(_.filter((generation, _) => live.contains(generation)))

object Graph:
  def apply[C](initial: C): Graph[C] = new Graph(initial)

  enum Problem extends KernelProblem derives CanEqual:
    case Closed

    def outcome: Outcome = this match
      case Closed => Outcome.Unavailable

  final private case class State[C](
      current: Generation.Number,
      config: C,
      pins: Map[Generation.Number, Int],
      phase: Phase
  )

  private enum Phase derives CanEqual:
    case Open, Closed

  final private class Slot[C, A](val hot: Hot[A], build: Hot.Build[C, A]):
    def node: Plan.Node = Plan.Node(hot.name, hot.dependencies, hot.keys)

    def rebuild(config: C, generation: Generation.Number): Either[Problems, Unit] =
      build(Hot.Building(config, generation, hot)).map(value => hot.stage(generation, value))
