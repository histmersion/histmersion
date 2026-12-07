package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry}
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

abstract class Staged[A](plugin: Plugin.Info.Id, taken: Set[Registry.Id], admitted: Grants.Lent) extends Registry[A]:
  private val pending: AtomicReference[Vector[Staged.Contribution[A]]] = AtomicReference(Vector.empty)

  @tailrec final def add(id: Registry.Id, contribution: A^{scope}): Either[Plugin.Failure, Unit] =
    val before = pending.get()
    if admitted == Grants.Lent.Withheld then Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    else if taken.contains(id) || before.exists(_.id == id) then
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id")))
    else if pending.compareAndSet(
        before,
        before :+ new Staged.Contribution[A](
          plugin,
          id,
          NonEmptyVector.one(contribution)
        )
      )
    then Right(())
    else add(id, contribution)

  final def staged: Vector[Staged.Contribution[A]] = pending.get()

object Staged:
  final class Contribution[A] private[plugins] (
      val plugin: Plugin.Info.Id,
      val id: Registry.Id,
      private val retained: NonEmptyVector[A^]
  ):
    private[plugins] def stored: NonEmptyVector[A^] = retained

  object Contribution:
    def apply[A](plugin: Plugin.Info.Id, id: Registry.Id, value: A): Contribution[A] =
      new Contribution[A](plugin, id, NonEmptyVector.one(value))

  def over[A](plugin: Plugin.Info.Id, kept: Vector[Contribution[A]]): Staged[A]^ =
    val taken = kept.map(_.id).toSet
    new Staged[A](plugin, taken, Grants.Lent.Granted):
      val scope: Plugin.Generation = new Plugin.Generation {}
