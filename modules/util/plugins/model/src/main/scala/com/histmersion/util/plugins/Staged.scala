package com.histmersion
package util.plugins

import plugin.api.{Plugin, Registry}
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

abstract class Staged[A](
    plugin: Plugin.Info.Id,
    taken: Set[Registry.Id],
    admitted: Grants.Lent,
    kind: Staged.Kind = Staged.Kind.Other,
    ownership: Staged.Ownership = Staged.Ownership.External
) extends Registry[A]:
  private val pending: AtomicReference[Option[Vector[Staged.Contribution[A]]]] = AtomicReference(Some(Vector.empty))

  @tailrec final def add(id: Registry.Id, contribution: A^{scope}): Either[Plugin.Failure, Unit] =
    val before = pending.get()
    if admitted == Grants.Lent.Withheld then Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    else if before.isEmpty then Left(Plugin.Failure.Refused(Plugin.Failure.Reason("registration-over")))
    else if kind.parse(id, ownership).isLeft || taken.contains(id) || before.exists(_.exists(_.id == id)) then
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id")))
    else if pending.compareAndSet(
        before,
        before.map(
          _ :+ new Staged.Contribution[A](
            plugin,
            id,
            NonEmptyVector.one(contribution)
          )
        )
      )
    then Right(())
    else add(id, contribution)

  final def staged: Vector[Staged.Contribution[A]] = pending.getAndSet(None).getOrElse(Vector.empty)

object Staged:
  enum Ownership derives CanEqual:
    case Host, External

  enum Kind derives CanEqual:
    case Catalogue, Gazetteer, Refiner, Media, Ai, Other

    def parse(id: Registry.Id, ownership: Ownership): Either[Plugin.Failure, Registry.Id] =
      val reserved = this match
        case Ai        => Set("anthropic", "openai", "local", "claude-code", "codex", "opencode")
        case Refiner   => Set("wikidata")
        case Catalogue => Set("gvp", "noaa", "wikidata", "smithsonian", "volcano", "ncei", "wd")
        case Gazetteer =>
          Set("cliopatria", "awmc", "chronontology", "land", "periodo", "geonames", "wikidata", "lpf", "tgn")
        case Media =>
          Set(
            "wikidata",
            "depicts",
            "met",
            "cleveland",
            "aic",
            "loc",
            "pleiades",
            "opencontext",
            "smithsonian",
            "europeana"
          )
        case Other => Set.empty[String]
      Either.cond(
        this == Other || (id.plain.matches("[a-z0-9][a-z0-9-]*") &&
          (ownership == Ownership.Host || !reserved.contains(id.plain))),
        id,
        Plugin.Failure.Invalid(Plugin.Failure.Field("id"))
      )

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
