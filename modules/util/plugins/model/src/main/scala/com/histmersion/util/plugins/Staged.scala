package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry}
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

final class Staged[A](plugin: Plugin.Info.Id, taken: Set[Registry.Id]) extends Registry[A]:
  private val pending: AtomicReference[Vector[Staged.Contribution[A]]] = AtomicReference(Vector.empty)

  @tailrec def add(id: Registry.Id, contribution: A): Either[Plugin.Failure, Unit] =
    val before = pending.get()
    if taken.contains(id) || before.exists(_.id == id) then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id")))
    else if pending.compareAndSet(before, before :+ Staged.Contribution(plugin, id, contribution)) then Right(())
    else add(id, contribution)

  def staged: Vector[Staged.Contribution[A]] = pending.get()

object Staged:
  final case class Contribution[A](plugin: Plugin.Info.Id, id: Registry.Id, value: A)

  def over[A](plugin: Plugin.Info.Id, kept: Vector[Contribution[A]]): Staged[A] =
    Staged(plugin, kept.map(_.id).toSet)
