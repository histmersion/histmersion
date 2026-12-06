package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.{Record, Referable, Referables, Reference}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ListedSuite extends FunSuite:
  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private val hittite = Target.Key("hittite2003")
  private val beckman = Target.Key("beckman2003")
  private val removed = Referable.Removed.of(Clock.fixed(Instant.parse("2026-12-04T11:00:00Z"), ZoneOffset.UTC))

  private def item(key: Target.Key, id: Option[Id[Record]]): Target.Item = Target.Item(Reference.Kind.Source, key, id)

  test("an item is shown under its current key and title, else the label it was kept with"):
    val kept = item(hittite, Some(uid(1L)))
    val old = Some(Target.Label("old"))
    def shown(described: Referable.Described): Listed.Shown =
      Listed.Shown.of(kept, old, Map(kept.reference -> described))
    assertEquals(Listed.Shown.of(kept, old, Map.empty), Listed.Shown(kept, old, Referable.State.Live))
    assertEquals(
      shown(Referable.Described(beckman, Some(Target.Label("Beckman")), Referable.State.Renamed(beckman))),
      Listed.Shown(item(beckman, Some(uid(1L))), Some(Target.Label("Beckman")), Referable.State.Renamed(beckman))
    )
    assertEquals(
      shown(Referable.Described(hittite, None, Referable.State.Deleted(removed))),
      Listed.Shown(kept, old, Referable.State.Deleted(removed))
    )

  test("a target that is no item is shown as kept"):
    val span = Target.Span(Period.from(start = Year(-1200L), end = Year(-1100L)).getOrElse(fail("a period")))
    assertEquals(
      Listed.Shown.of(span, Some(Target.Label("collapse")), Map.empty),
      Listed.Shown(span, Some(Target.Label("collapse")), Referable.State.Live)
    )

  test("records are listed in order, each with its target shown"):
    val sources = Referable.InMemory(Reference.Kind.Source, AtomicReference(Referable.Records.empty))
    sources.put(hittite, Target.Label("Hittite texts"), None)
    val referables = Referables.of(Vector(sources)).fold(problems => fail(problems.toString), identity)
    val eruption: Target = Target.Item(Reference.Kind.Event, Target.Key("thera"), None)
    val kept = Vector(item(hittite, None) -> Some(Target.Label("kept")), eruption -> Some(Target.Label("Thera")))
    assertEquals(
      Listed.of(referables, kept)(target = _._1, stored = _._2),
      Right(
        Vector(
          Listed(
            kept(0),
            Listed.Shown(item(hittite, None), Some(Target.Label("Hittite texts")), Referable.State.Live)
          ),
          Listed(kept(1), Listed.Shown(eruption, Some(Target.Label("Thera")), Referable.State.Live))
        )
      )
    )

  test("an item resolves to its owner's reference, and any other target stays as it is"):
    val sources = Referable.InMemory(Reference.Kind.Source, AtomicReference(Referable.Records.empty))
    sources.put(hittite, Target.Label("Hittite texts"), Some(uid(1L)))
    val referables = Referables.of(Vector(sources)).fold(problems => fail(problems.toString), identity)
    assertEquals(Target.resolved(item(hittite, None), referables), Right(item(hittite, Some(uid(1L)))))
    val span = Target.Span(Period.from(start = Year(-1200L), end = Year(-1100L)).getOrElse(fail("a period")))
    assertEquals(Target.resolved(span, referables), Right(span))

  test("a target's shape is its item's kind or its form"):
    assertEquals(Target.shape(item(hittite, None)), Target.Shape.Item(Reference.Kind.Source))
    assertEquals(
      Target.shape(Target.View(state = None, at = None, zoom = None, period = None)),
      Target.Shape.View
    )
