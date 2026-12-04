package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Record
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReferablesSuite extends FunSuite:
  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private def owner(kind: Target.Kind): Referable.InMemory =
    Referable.InMemory(kind, AtomicReference(Referable.Records.empty))

  private def registered(all: Vector[Referable]): Referables =
    Referables.of(all).fold(problems => fail(problems.toString), identity)

  private def refusals[A](result: Either[Problems, A]): Vector[Referable.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Referable.Problem =>
      problem
    }

  private val hittite: Target.Item = Target.Item(Target.Kind.Source, Target.Key("hittite2003"), None)
  private val troy: Target.Item = Target.Item(Target.Kind.Article, Target.Key("troy"), None)
  private val eruption: Target.Item = Target.Item(Target.Kind.Event, Target.Key("thera"), None)

  test("a kind claimed twice is refused"):
    assertEquals(
      refusals(Referables.of(Vector(owner(Target.Kind.Source), owner(Target.Kind.Source)))),
      Vector(Referable.Problem.Claimed(Target.Kind.Source))
    )

  test("an item resolves through its kind's owner, and stays as asked where nothing knows it"):
    val sources = owner(Target.Kind.Source)
    sources.put(hittite.key, Target.Label("Hittite texts"), Some(uid(1L)))
    val referables = registered(Vector(sources, owner(Target.Kind.Article)))
    val known: Target.Item = Target.Item(Target.Kind.Source, hittite.key, Some(uid(1L)))
    assertEquals(referables.resolved(hittite), Right(known))
    assertEquals(referables.resolved(troy), Right(troy))
    assertEquals(referables.resolved(eruption), Right(eruption))
    assertEquals(referables.missing, Set(Target.Kind.Event, Target.Kind.Place, Target.Kind.Picture, Target.Kind.Goal))

  test("items are described by their kinds' owners, together"):
    val sources = owner(Target.Kind.Source)
    val articles = owner(Target.Kind.Article)
    sources.put(hittite.key, Target.Label("Hittite texts"), None)
    articles.put(troy.key, Target.Label("Troy"), None)
    val referables = registered(Vector(sources, articles))
    assertEquals(
      referables.describe(Set(hittite, troy, eruption)),
      Right(
        Map(
          hittite -> Referable.Described(hittite.key, Some(Target.Label("Hittite texts")), Referable.State.Live),
          troy -> Referable.Described(troy.key, Some(Target.Label("Troy")), Referable.State.Live)
        )
      )
    )

  test("records are listed in order, each with its target shown"):
    val sources = owner(Target.Kind.Source)
    sources.put(hittite.key, Target.Label("Hittite texts"), None)
    val referables = registered(Vector(sources))
    val kept = Vector(hittite -> Some(Target.Label("kept")), eruption -> Some(Target.Label("Thera")))
    assertEquals(
      referables.listed(kept)(target = _._1, stored = _._2),
      Right(
        Vector(
          Listed(kept(0), Referable.Shown(hittite, Some(Target.Label("Hittite texts")), Referable.State.Live)),
          Listed(kept(1), Referable.Shown(eruption, Some(Target.Label("Thera")), Referable.State.Live))
        )
      )
    )
