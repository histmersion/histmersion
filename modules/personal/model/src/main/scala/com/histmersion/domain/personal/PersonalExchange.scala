package com.histmersion
package domain.personal

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.{Record, Reference}

import hearth.kindlings.optics.syntax.*

import scala.math.Ordering.Implicits.infixOrderingOps

trait PersonalExchange:
  def notes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[PersonalExchange.Kept[Note]]]
  def bookmarks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[PersonalExchange.Kept[Bookmark]]]
  def marks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[ReadMark]]
  def note(value: PersonalExchange.Kept[Note])(using WriteTx): Either[Problems, Unit]
  def bookmark(value: PersonalExchange.Kept[Bookmark])(using WriteTx): Either[Problems, Unit]
  def mark(value: ReadMark)(using WriteTx): Either[Problems, Unit]

object PersonalExchange:
  final case class Kept[A](value: A, removed: Option[Personal.Time])

  final case class Rows(
      notes: Vector[Kept[Note]],
      bookmarks: Vector[Kept[Bookmark]],
      marks: Vector[ReadMark]
  )

  object Rows:
    def empty: Rows = Rows(Vector.empty, Vector.empty, Vector.empty)

    def localized(rows: Rows, mapped: Map[Id[Record], Id[Record]], keys: Map[Id[Record], Target.Key]): Rows =
      retargeted(rows)(item =>
        item.uid.flatMap(mapped.get).fold(item)(uid => Target.Item(item.kind, keys.getOrElse(uid, item.key), Some(uid)))
      )

    def relinked(rows: Rows, citekeys: Map[Target.Key, Target.Key]): Rows =
      retargeted(rows)(item =>
        if item.kind != Reference.Kind.Source then item
        else citekeys.get(item.key).fold(item)(key => Target.Item(item.kind, key, item.uid))
      )

    def targets(rows: Rows): Vector[Target] =
      rows.notes.map(_.value.target) ++ rows.bookmarks.map(_.value.target) ++ rows.marks.map(_.item)

    private def retargeted(rows: Rows)(moved: Target.Item => Target.Item): Rows =
      def target(value: Target): Target = Target.item(value).fold(value)(moved)
      Rows(
        rows.notes.map(_.modify(_.value.target).using(target)),
        rows.bookmarks.map(_.modify(_.value.target).using(target)),
        rows.marks.map(_.modify(_.item).using(moved))
      )

  def changed[A](kept: Kept[A])(updated: A -> Personal.Time): Personal.Time =
    kept.removed.fold(updated(kept.value))(_.max(updated(kept.value)))

  def since(scope: Bundle.Scope): Option[Personal.Time] = scope.since.map(Personal.Time.lift.carried(_))

  def merged(held: Rows, offered: Rows): Rows =
    Rows(
      offered.notes.flatMap(note => written(note, held.notes.find(_.value.id == note.value.id))(_.updated)),
      offered.bookmarks.flatMap { bookmark =>
        val sameItem = Option
          .when(bookmark.removed.isEmpty)(item(bookmark.value))
          .flatten
          .flatMap(wanted => held.bookmarks.find(kept => kept.removed.isEmpty && item(kept.value).contains(wanted)))
        val counterpart = sameItem.orElse(held.bookmarks.find(_.value.id == bookmark.value.id))
        written(bookmark, counterpart)(_.updated).map(kept =>
          counterpart.fold(kept)(found => kept.modify(_.value.id).setTo(found.value.id))
        )
      },
      offered.marks.flatMap { mark =>
        val found = held.marks.find(kept => markKey(kept) == markKey(mark))
        written(Kept(mark, None), found.map(Kept(_, None)))(_.updated).map(kept =>
          found.fold(kept.value)(value => kept.value.modify(_.id).setTo(value.id))
        )
      }
    )

  private def written[A](offered: Kept[A], held: Option[Kept[A]])(updated: A -> Personal.Time): Option[Kept[A]] =
    Option.when(held.forall(found => changed(offered)(updated) > changed(found)(updated)))(offered)

  private def item(bookmark: Bookmark): Option[(Personal.Owner, Reference.Kind, Target.Key)] =
    Target.item(bookmark.target).map(found => (bookmark.owner, found.kind, found.key))

  private def markKey(mark: ReadMark): (Personal.Owner, Reference.Kind, Target.Key) =
    (mark.owner, mark.item.kind, mark.item.key)

  trait Repository extends PersonalExchange

  def apply(repository: Repository): PersonalExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends PersonalExchange:
    def notes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Note]]] = repository.notes(scope)
    def bookmarks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Bookmark]]] =
      repository.bookmarks(scope)
    def marks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[ReadMark]] = repository.marks(scope)
    def note(value: Kept[Note])(using WriteTx): Either[Problems, Unit] = repository.note(value)
    def bookmark(value: Kept[Bookmark])(using WriteTx): Either[Problems, Unit] = repository.bookmark(value)
    def mark(value: ReadMark)(using WriteTx): Either[Problems, Unit] = repository.mark(value)

  final class InMemory(
      notesHeld: SharedState[Map[Id[Note], Note]],
      bookmarksHeld: SharedState[Map[Id[Bookmark], Bookmark]],
      marksHeld: SharedState[Map[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]]
  ) extends PersonalExchange:
    def notes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Note]]] = Right(
      notesHeld
        .get()
        .values
        .toVector
        .filter(note => since(scope).forall(_ < note.updated))
        .sortWith((one, other) => one.id.precedes(other.id))
        .map(Kept(_, None))
    )

    def bookmarks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Bookmark]]] = Right(
      bookmarksHeld
        .get()
        .values
        .toVector
        .filter(bookmark => since(scope).forall(_ < bookmark.updated))
        .sortWith((one, other) => one.id.precedes(other.id))
        .map(Kept(_, None))
    )

    def marks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[ReadMark]] = Right(
      marksHeld
        .get()
        .values
        .toVector
        .filter(mark => since(scope).forall(_ < mark.updated))
        .sortWith((one, other) => one.id.precedes(other.id))
    )

    def note(value: Kept[Note])(using WriteTx): Either[Problems, Unit] = notesHeld.joined {
      val _ = notesHeld.updateAndGet(held =>
        value.removed.fold(held.updated(value.value.id, value.value))(_ => held - value.value.id)
      )
      Right(())
    }

    def bookmark(value: Kept[Bookmark])(using WriteTx): Either[Problems, Unit] = bookmarksHeld.joined {
      val _ = bookmarksHeld.updateAndGet(held =>
        value.removed.fold(held.updated(value.value.id, value.value))(_ => held - value.value.id)
      )
      Right(())
    }

    def mark(value: ReadMark)(using WriteTx): Either[Problems, Unit] = marksHeld.joined {
      val _ = marksHeld.updateAndGet(_.updated(markKey(value), value))
      Right(())
    }
