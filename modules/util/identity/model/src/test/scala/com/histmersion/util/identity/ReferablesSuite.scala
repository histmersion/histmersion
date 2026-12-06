package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReferablesSuite extends FunSuite:
  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private def owner(kind: Reference.Kind): Referable.InMemory =
    Referable.InMemory(kind, AtomicReference(Referable.Records.empty))

  private def registered(all: Vector[Referable]): Referables =
    Referables.of(all).fold(problems => fail(problems.toString), identity)

  private def refusals[A](result: Either[Problems, A]): Vector[Referable.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Referable.Problem =>
      problem
    }

  private val hittite = Reference(Reference.Kind.Source, Reference.Key("hittite2003"), None)
  private val troy = Reference(Reference.Kind.Article, Reference.Key("troy"), None)
  private val eruption = Reference(Reference.Kind.Event, Reference.Key("thera"), None)

  test("a kind claimed twice is refused"):
    assertEquals(
      refusals(Referables.of(Vector(owner(Reference.Kind.Source), owner(Reference.Kind.Source)))),
      Vector(Referable.Problem.Claimed(Reference.Kind.Source))
    )

  test("a reference resolves through its kind's owner, and stays as asked where nothing knows it"):
    val sources = owner(Reference.Kind.Source)
    sources.put(hittite.key, Reference.Label("Hittite texts"), Some(uid(1L)))
    val referables = registered(Vector(sources, owner(Reference.Kind.Article)))
    val known = Reference(Reference.Kind.Source, hittite.key, Some(uid(1L)))
    assertEquals(referables.resolved(hittite), Right(known))
    assertEquals(referables.resolved(troy), Right(troy))
    assertEquals(referables.resolved(eruption), Right(eruption))
    assertEquals(
      referables.missing,
      Set(Reference.Kind.Event, Reference.Kind.Place, Reference.Kind.Picture, Reference.Kind.Goal)
    )

  test("references are described by their kinds' owners, together"):
    val sources = owner(Reference.Kind.Source)
    val articles = owner(Reference.Kind.Article)
    sources.put(hittite.key, Reference.Label("Hittite texts"), None)
    articles.put(troy.key, Reference.Label("Troy"), None)
    val referables = registered(Vector(sources, articles))
    assertEquals(
      referables.describe(Set(hittite, troy, eruption)),
      Right(
        Map(
          hittite -> Referable.Described(hittite.key, Some(Reference.Label("Hittite texts")), Referable.State.Live),
          troy -> Referable.Described(troy.key, Some(Reference.Label("Troy")), Referable.State.Live)
        )
      )
    )
