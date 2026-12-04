package com.histmersion.util.runtime

import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

final class Hot[A] private[runtime] (
    val name: Plan.Name,
    val dependencies: Vector[Plan.Name],
    val keys: Vector[Plan.Key],
    release: Hot.Release[A]
):
  private val versions = AtomicReference(Vector.empty[Hot.Version[A]])

  def value(using pinned: Hot.Pinned): A = at(pinned.generation)

  private[runtime] def at(generation: Generation.Number): A =
    versions
      .get()
      .filter(version => Generation.Number.atOrBefore(version.generation, generation))
      .lastOption
      .fold(throw IllegalStateException(s"$name has no value in generation $generation"))(_.value)

  private[runtime] def stage(generation: Generation.Number, value: A): Unit =
    val _ = versions.updateAndGet(_ :+ Hot.Version(generation, value))

  private[runtime] def unstage(generation: Generation.Number): Unit =
    retire(version => version.generation == generation)

  private[runtime] def sweep(live: Set[Generation.Number], current: Generation.Number): Unit =
    val held = versions.get()
    val needed = live.flatMap(generation =>
      held.filter(version => Generation.Number.atOrBefore(version.generation, generation)).lastOption
    )
    retire(version => Generation.Number.atOrBefore(version.generation, current) && !needed.contains(version))

  private[runtime] def closeAll(): Unit = retire(_ => true)

  private def retire(gone: Hot.Version[A] => Boolean): Unit =
    val before = versions.get()
    val leaving = before.filter(gone)
    if leaving.nonEmpty then
      if versions.compareAndSet(before, before.filterNot(gone)) then
        leaving.foreach(version => release.release(version.value))
      else retire(gone)

object Hot:
  trait Release[A]:
    def release(value: A): Unit

  object Release:
    def nothing[A]: Release[A] = _ => ()

  final case class Version[A](generation: Generation.Number, value: A)

  final class Pinned private[runtime] (val generation: Generation.Number)

  final class Building[C] private[runtime] (val config: C, generation: Generation.Number, of: Hot[?]):
    def apply[B](dependency: Hot[B]): B =
      if of.dependencies.contains(dependency.name) then dependency.at(generation)
      else throw IllegalArgumentException(s"${of.name} reads ${dependency.name} without declaring it")

  type Build[C, A] = Building[C] -> Either[Problems, A]
