package com.histmersion
package domain.personal

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.{Origin, Record, Reference}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class PersonalExchangeSuite extends FunSuite:
  private def at(minute: Int): Personal.Time =
    Personal.Time.of(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z").plusSeconds(60L * minute), ZoneOffset.UTC))

  private def id[A](low: Long): Id[A] = Id.v7[A](Instant.parse("2030-01-01T00:00:00Z"), Id.Random(high = 7L, low = low))

  private val origin: Id[Origin] = id[Origin](99L)
  private val storm: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_storm"), None)
  private val bundled: Id[Record] = id[Record](41L)
  private val here: Id[Record] = id[Record](42L)
  private val folded: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_storm"), Some(bundled))

  private def note(number: Long, updated: Int, body: Note.Body = Note.Body("walls")): Note =
    Note(
      id(number),
      Personal.Owner.Local,
      storm,
      body,
      None,
      Creator.unrecorded,
      origin,
      created = at(0),
      updated = at(updated)
    )

  private def bookmark(number: Long, updated: Int, label: Bookmark.Label): Bookmark =
    Bookmark(
      id(number),
      Personal.Owner.Local,
      storm,
      Some(label),
      None,
      Creator.unrecorded,
      origin,
      created = at(0),
      updated = at(updated)
    )

  private def mark(number: Long, updated: Int): ReadMark =
    ReadMark(
      id(number),
      Personal.Owner.Local,
      storm,
      None,
      read = Some(at(updated)),
      opened = None,
      origin,
      created = at(0),
      updated = at(updated)
    )

  private def rows(
      notes: Vector[PersonalExchange.Kept[Note]] = Vector.empty,
      bookmarks: Vector[PersonalExchange.Kept[Bookmark]] = Vector.empty,
      marks: Vector[ReadMark] = Vector.empty
  ): PersonalExchange.Rows = PersonalExchange.Rows(notes, bookmarks, marks)

  private def kept[A](value: A, removed: Option[Personal.Time] = None): PersonalExchange.Kept[A] =
    PersonalExchange.Kept(value, removed)

  test("a note absent here is written; a note changed later on either side wins"):
    val older = kept(note(1L, 1))
    val newer = kept(note(1L, 2, Note.Body("gates")))
    assertEquals(PersonalExchange.merged(held = rows(), offered = rows(notes = Vector(older))).notes, Vector(older))
    assertEquals(
      PersonalExchange.merged(held = rows(notes = Vector(older)), offered = rows(notes = Vector(newer))).notes,
      Vector(newer)
    )
    assertEquals(
      PersonalExchange.merged(held = rows(notes = Vector(newer)), offered = rows(notes = Vector(older))).notes,
      Vector.empty
    )

  test("a removal travels as a change at the time it was made"):
    val held = kept(note(1L, 2))
    val removed = kept(note(1L, 1), Some(at(3)))
    assertEquals(
      PersonalExchange.merged(held = rows(notes = Vector(held)), offered = rows(notes = Vector(removed))).notes,
      Vector(removed)
    )

  test("a live bookmark of an item held here under another id is the same bookmark, kept under the id here"):
    val here = kept(bookmark(1L, 1, Bookmark.Label("here")))
    val there = kept(bookmark(2L, 2, Bookmark.Label("there")))
    val written =
      PersonalExchange.merged(held = rows(bookmarks = Vector(here)), offered = rows(bookmarks = Vector(there)))
    assertEquals(written.bookmarks.map(_.value.id), Vector(here.value.id))
    assertEquals(written.bookmarks.flatMap(_.value.label), Vector(Bookmark.Label("there")))
    assertEquals(
      PersonalExchange
        .merged(held = rows(bookmarks = Vector(there)), offered = rows(bookmarks = Vector(here)))
        .bookmarks,
      Vector.empty
    )

  test("a read mark is one per person and item; the later one wins under the id here"):
    val here = mark(1L, 1)
    val there = mark(2L, 2)
    assertEquals(
      PersonalExchange.merged(held = rows(marks = Vector(here)), offered = rows(marks = Vector(there))).marks.map(_.id),
      Vector(here.id)
    )
    assertEquals(
      PersonalExchange.merged(held = rows(marks = Vector(there)), offered = rows(marks = Vector(here))).marks,
      Vector.empty
    )

  private def aimed(item: Target.Item): PersonalExchange.Rows =
    rows(
      Vector(kept(note(1L, 1)).modify(_.value.target).setTo(item)),
      Vector(kept(bookmark(2L, 1, Bookmark.Label("b"))).modify(_.value.target).setTo(item)),
      Vector(mark(3L, 1).modify(_.item).setTo(item))
    )

  test("a mark of a record a merge folds follows it to the record here, under its key here"):
    val moved = PersonalExchange.Rows.localized(
      aimed(folded),
      Map(bundled -> here),
      Map(here -> Target.Key("zzalpha2001_home"))
    )
    val expected = Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_home"), Some(here))
    assertEquals(PersonalExchange.Rows.targets(moved), Vector.fill(3)(expected))
    assertEquals(
      PersonalExchange.Rows.localized(moved, Map(bundled -> here), Map(here -> Target.Key("zzalpha2001_home"))),
      moved
    )

  test("a fold whose record here has no known key keeps the key and moves the uid"):
    val moved = PersonalExchange.Rows.localized(aimed(folded), Map(bundled -> here), Map.empty)
    assertEquals(
      PersonalExchange.Rows.targets(moved),
      Vector.fill(3)(Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_storm"), Some(here)))
    )

  test("a mark of a record no fold names, or of no record, is left as it is"):
    val other = aimed(Target.Item(Reference.Kind.Source, Target.Key("zzbeta"), Some(id[Record](43L))))
    assertEquals(PersonalExchange.Rows.localized(other, Map(bundled -> here), Map.empty), other)
    assertEquals(PersonalExchange.Rows.localized(aimed(storm), Map(bundled -> here), Map.empty), aimed(storm))
    val point = rows(notes =
      Vector(
        kept(note(4L, 1))
          .modify(_.value.target)
          .setTo(Target.Point(LatLon(Latitude(39.25), Longitude(35.5)), None, None))
      )
    )
    assertEquals(PersonalExchange.Rows.localized(point, Map(bundled -> here), Map.empty), point)

  test("a renamed citekey moves the marks of that source and of nothing else"):
    val keys = Map(Target.Key("zzalpha2001_storm") -> Target.Key("zzalpha2001_storm_b"))
    assertEquals(
      PersonalExchange.Rows.targets(PersonalExchange.Rows.relinked(aimed(folded), keys)),
      Vector.fill(3)(Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_storm_b"), Some(bundled)))
    )
    val article = aimed(Target.Item(Reference.Kind.Article, Target.Key("zzalpha2001_storm"), None))
    assertEquals(PersonalExchange.Rows.relinked(article, keys), article)

  test("merging what is already held writes nothing"):
    val held = rows(Vector(kept(note(1L, 1))), Vector(kept(bookmark(2L, 1, Bookmark.Label("b")))), Vector(mark(3L, 1)))
    assertEquals(PersonalExchange.merged(held = held, offered = held), PersonalExchange.Rows.empty)

  test("the in-memory twin writes what a merge decides and reads it back in id order"):
    given WriteTx = new WriteTx {}
    val exchange = PersonalExchange.InMemory(SharedState(Map.empty), SharedState(Map.empty), SharedState(Map.empty))
    val second = note(2L, 1)
    val first = note(1L, 1)
    val _ = exchange.note(kept(second))
    val _ = exchange.note(kept(first))
    val _ = exchange.bookmark(kept(bookmark(3L, 1, Bookmark.Label("b"))))
    val _ = exchange.mark(mark(4L, 1))
    assertEquals(exchange.notes(Bundle.Scope(None)).map(_.map(_.value.id)), Right(Vector(first.id, second.id)))
    val _ = exchange.note(kept(first, Some(at(2))))
    assertEquals(exchange.notes(Bundle.Scope(None)).map(_.map(_.value.id)), Right(Vector(second.id)))
    assertEquals(exchange.bookmarks(Bundle.Scope(None)).map(_.size), Right(1))
    assertEquals(exchange.marks(Bundle.Scope(None)).map(_.size), Right(1))
