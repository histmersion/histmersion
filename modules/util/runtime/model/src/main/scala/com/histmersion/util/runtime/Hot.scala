package com.histmersion.util.runtime

import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

final class Hot[A] private[runtime] (
    val name: Plan.Name,
    val dependencies: Vector[Plan.Name],
    val keys: Vector[Plan.Key],
    release: Hot.Release[A],
    publish: Hot.Publish[A]
):
  private val versions: AtomicReference[Vector[Hot.Version[A]]] = AtomicReference(Vector.empty)
  private val retired: AtomicReference[Vector[Hot.Version[A]]] = AtomicReference(Vector.empty)

  def value(using pinned: Hot.Pinned): A = at(pinned.generation)

  private[runtime] def at(generation: Generation.Number): A =
    held(generation).getOrElse(throw IllegalStateException(s"$name has no value in generation $generation"))

  private[runtime] def held(generation: Generation.Number): Option[A] =
    versions
      .get()
      .filter(version => Generation.Number.atOrBefore(one = version.generation, other = generation))
      .lastOption
      .map(_.value)

  private[runtime] def concerning(changed: Set[Plan.Key]): Set[Plan.Key] =
    changed.filter(key => keys.exists(key.overlaps))

  private[runtime] def stage(generation: Generation.Number, value: A): Unit =
    val _ = versions.updateAndGet(_ :+ Hot.Version(generation, value))

  private[runtime] def unstage(generation: Generation.Number): Unit =
    released(taken(versions, version => version.generation == generation))

  private[runtime] def published(generation: Generation.Number)(using Hot.Pinned): Either[Problems, Unit] =
    publish.published(at(generation))

  private[runtime] def sweep(live: Set[Generation.Number], current: Generation.Number): Unit =
    val held = versions.get()
    val needed = live.flatMap(generation =>
      held.filter(version => Generation.Number.atOrBefore(one = version.generation, other = generation)).lastOption
    )
    retire(
      taken(
        versions,
        version => Generation.Number.atOrBefore(one = version.generation, other = current) && !needed(version)
      )
    )

  private[runtime] def settle(): Unit =
    released(taken(retired, version => release.use(version.value) == Hot.Use.Idle))

  private[runtime] def draining: Vector[Hot.Draining] =
    retired.get().map(version => Hot.Draining(node = name, generation = version.generation))

  private[runtime] def closeAll(): Unit =
    retire(taken(versions, _ => true))
    released(taken(retired, _ => true))

  private def retire(leaving: Vector[Hot.Version[A]]): Unit =
    if leaving.nonEmpty then
      val _ = retired.updateAndGet(_ ++ leaving)
      settle()

  private def released(leaving: Vector[Hot.Version[A]]): Unit =
    leaving.foreach(version => release.release(version.value))

  @tailrec private def taken(
      from: AtomicReference[Vector[Hot.Version[A]]],
      gone: Hot.Version[A] => Boolean
  ): Vector[Hot.Version[A]] =
    val before = from.get()
    val leaving = before.filter(gone)
    if leaving.isEmpty then Vector.empty
    else if from.compareAndSet(before, before.filterNot(gone)) then leaving
    else taken(from, gone)

object Hot:
  trait Release[A]:
    def release(value: A): Unit
    def use(value: A): Use

  object Release:
    def idle[A](releasing: A -> Unit): Release[A] = new Release[A]:
      def release(value: A): Unit = releasing(value)
      def use(value: A): Use = Use.Idle

    def nothing[A]: Release[A] = idle(_ => ())

  enum Use derives CanEqual:
    case Idle, Busy

  trait Publish[A]:
    def published(value: A)(using Pinned): Either[Problems, Unit]

  object Publish:
    def nothing[A]: Publish[A] = new Publish[A]:
      def published(value: A)(using Pinned): Either[Problems, Unit] = Right(())

  final case class Version[A](generation: Generation.Number, value: A)

  final case class Draining(node: Plan.Name, generation: Generation.Number) derives CanEqual

  final class Pinned private[runtime] (val generation: Generation.Number)

  final class Building[C, A] private[runtime] (
      val config: C,
      val previous: Option[A],
      val changed: Set[Plan.Key],
      generation: Generation.Number,
      of: Hot[A]
  ):
    def apply[B](dependency: Hot[B]): B =
      if of.dependencies.contains(dependency.name) then dependency.at(generation)
      else throw IllegalArgumentException(s"${of.name} reads ${dependency.name} without declaring it")

  type Build[C, L, A] = Building[C, A] -> L^ ?-> Either[Problems, A]
