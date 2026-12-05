package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReadablesSuite extends FunSuite:
  private def owner(kind: Reference.Kind): Readable.InMemory =
    Readable.InMemory(kind, AtomicReference(Vector.empty[Readable.Unread]))

  private def refusals[A](result: Either[Problems, A]): Vector[Readable.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Readable.Problem =>
      problem
    }

  private def kept(reference: Reference, title: Reference.Label): Readable.Unread =
    Readable.Unread(
      reference = reference,
      title = title,
      authors = Vector.empty,
      year = None,
      status = None,
      period = None
    )

  private def everything: Paging = Paging.first(Paging.Size(10))

  private val uid = Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 1L))
  private val hittite = Reference(Reference.Kind.Source, Reference.Key("hittite2003"), Some(uid))
  private val amarna = Reference(Reference.Kind.Source, Reference.Key("amarna"), None)

  test("a kind claimed twice is refused"):
    assertEquals(
      refusals(Readables.of(Vector(owner(Reference.Kind.Source), owner(Reference.Kind.Source)))),
      Vector(Readable.Problem.Claimed(Reference.Kind.Source))
    )

  test("a kind no owner keeps has nothing unread"):
    assertEquals(
      Readables.none.unread(Reference.Kind.Article, Set.empty, everything),
      Right(Paging.Paged(Vector.empty[Readable.Unread], Paging.Total(0)))
    )

  test("a reference read is not unread, matched by its key or, renamed since, by its uid"):
    val sources = owner(Reference.Kind.Source)
    sources.put(kept(hittite, Reference.Label("Hittite texts")))
    sources.put(kept(amarna, Reference.Label("Amarna letters")))
    val readables = Readables.of(Vector(sources)).fold(problems => fail(problems.toString), identity)
    val readBefore = Reference(Reference.Kind.Source, Reference.Key("hittite-old"), Some(uid))
    assertEquals(
      readables.unread(Reference.Kind.Source, Set(readBefore), everything).map(_.items.map(_.reference)),
      Right(Vector(amarna))
    )
    sources.rename(from = amarna.key, to = Reference.Key("amarna-letters"))
    assertEquals(
      readables.unread(Reference.Kind.Source, Set(amarna), everything).map(_.items.map(_.reference.key)),
      Right(Vector(Reference.Key("amarna-letters"), hittite.key))
    )
    sources.remove(hittite.key)
    assertEquals(readables.unread(Reference.Kind.Source, Set.empty, everything).map(_.total), Right(Paging.Total(1)))
