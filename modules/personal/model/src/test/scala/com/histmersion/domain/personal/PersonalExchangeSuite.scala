package com.histmersion
package domain.personal

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.{Origin, Reference}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class PersonalExchangeSuite extends FunSuite:
  private def at(minute: Int): Personal.Time =
    Personal.Time.of(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z").plusSeconds(60L * minute), ZoneOffset.UTC))

  private def id[A](low: Long): Id[A] = Id.v7[A](Instant.parse("2030-01-01T00:00:00Z"), Id.Random(high = 7L, low = low))

  private val origin: Id[Origin] = id[Origin](99L)
  private val storm: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("zzalpha2001_storm"), None)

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
