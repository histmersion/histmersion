package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Record
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReadablesSuite extends FunSuite:
  private def owner(kind: Target.Kind): Readable.InMemory =
    Readable.InMemory(kind, AtomicReference(Vector.empty[Readable.Unread]))

  private def refusals[A](result: Either[Problems, A]): Vector[Readable.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Readable.Problem =>
      problem
    }

  private def kept(item: Target.Item, title: Target.Label): Readable.Unread =
    Readable.Unread(item = item, title = title, authors = Vector.empty, year = None, status = None, period = None)

  private def everything: Paging = Paging.first(Paging.Size(10))

  private val uid = Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 1L))
  private val hittite: Target.Item = Target.Item(Target.Kind.Source, Target.Key("hittite2003"), Some(uid))
  private val amarna: Target.Item = Target.Item(Target.Kind.Source, Target.Key("amarna"), None)

  test("a kind claimed twice is refused"):
    assertEquals(
      refusals(Readables.of(Vector(owner(Target.Kind.Source), owner(Target.Kind.Source)))),
      Vector(Readable.Problem.Claimed(Target.Kind.Source))
    )

  test("a kind no owner keeps has nothing unread"):
    assertEquals(
      Readables.none.unread(Target.Kind.Article, Set.empty, everything),
      Right(Paging.Paged(Vector.empty[Readable.Unread], Paging.Total(0)))
    )

  test("an item read is not unread, matched by its key or, renamed since, by its uid"):
    val sources = owner(Target.Kind.Source)
    sources.put(kept(hittite, Target.Label("Hittite texts")))
    sources.put(kept(amarna, Target.Label("Amarna letters")))
    val readables = Readables.of(Vector(sources)).fold(problems => fail(problems.toString), identity)
    val readBefore: Target.Item = Target.Item(Target.Kind.Source, Target.Key("hittite-old"), Some(uid))
    assertEquals(
      readables.unread(Target.Kind.Source, Set(readBefore), everything).map(_.items.map(_.item)),
      Right(Vector(amarna))
    )
    sources.rename(from = amarna.key, to = Target.Key("amarna-letters"))
    assertEquals(
      readables.unread(Target.Kind.Source, Set(amarna), everything).map(_.items.map(_.item.key)),
      Right(Vector(Target.Key("amarna-letters"), hittite.key))
    )
    sources.remove(hittite.key)
    assertEquals(readables.unread(Target.Kind.Source, Set.empty, everything).map(_.total), Right(Paging.Total(1)))

  test("a target's shape is its item's kind or its form"):
    assertEquals(Target.shape(hittite), Target.Shape.Item(Target.Kind.Source))
    assertEquals(
      Target.shape(Target.View(state = None, at = None, zoom = None, period = None)),
      Target.Shape.View
    )
