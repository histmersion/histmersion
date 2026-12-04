package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.Record
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReferableSuite extends FunSuite:
  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private def sources: Referable.InMemory =
    Referable.InMemory(Target.Kind.Source, AtomicReference(Referable.Records.empty))

  private val hittite = Target.Key("hittite2003")
  private val beckman = Target.Key("beckman2003")
  private val troy = Target.Key("troy")
  private val removed = Referable.Removed.of(Clock.fixed(Instant.parse("2026-12-04T11:00:00Z"), ZoneOffset.UTC))

  private def item(key: Target.Key, id: Option[Id[Record]]): Target.Item = Target.Item(Target.Kind.Source, key, id)

  test("a record resolves by its key or an old one, with its uid, and nothing else resolves"):
    val referable = sources
    referable.put(hittite, Target.Label("Hittite texts"), Some(uid(1L)))
    referable.rename(from = hittite, to = beckman)
    assertEquals(referable.resolve(Target.Kind.Source, beckman), Right(Some(item(beckman, Some(uid(1L))))))
    assertEquals(referable.resolve(Target.Kind.Source, hittite), Right(Some(item(hittite, Some(uid(1L))))))
    assertEquals(referable.resolve(Target.Kind.Source, troy), Right(None))

  test("a record is described live, renamed, merged or deleted, by its uid where it has one"):
    val referable = sources
    referable.put(hittite, Target.Label("Hittite texts"), Some(uid(1L)))
    referable.put(troy, Target.Label("Troy"), Some(uid(2L)))
    referable.put(beckman, Target.Label("Beckman"), Some(uid(3L)))
    val asked = Set(item(hittite, Some(uid(1L))), item(troy, Some(uid(2L))), item(beckman, Some(uid(3L))))
    referable.rename(from = hittite, to = Target.Key("hittite2004"))
    referable.merge(from = troy, into = beckman)
    referable.delete(beckman, removed)
    assertEquals(
      referable.describe(asked),
      Right(
        Map(
          item(hittite, Some(uid(1L))) -> Referable.Described(
            Target.Key("hittite2004"),
            Some(Target.Label("Hittite texts")),
            Referable.State.Renamed(Target.Key("hittite2004"))
          ),
          item(troy, Some(uid(2L))) -> Referable.Described(troy, None, Referable.State.Deleted(removed)),
          item(beckman, Some(uid(3L))) -> Referable.Described(beckman, None, Referable.State.Deleted(removed))
        )
      )
    )

  test("a merged record is described as the one it went into while that one lives"):
    val referable = sources
    referable.put(troy, Target.Label("Troy"), Some(uid(2L)))
    referable.put(beckman, Target.Label("Beckman"), Some(uid(3L)))
    referable.merge(from = troy, into = beckman)
    assertEquals(
      referable.describe(Set(item(troy, Some(uid(2L))))),
      Right(
        Map(
          item(troy, Some(uid(2L))) -> Referable.Described(
            beckman,
            Some(Target.Label("Beckman")),
            Referable.State.MergedInto(item(beckman, Some(uid(3L))))
          )
        )
      )
    )

  test("a record without a uid is described by its key or an old key, and an unknown one not at all"):
    val referable = sources
    referable.put(hittite, Target.Label("Hittite texts"), None)
    referable.rename(from = hittite, to = beckman)
    assertEquals(
      referable.describe(Set(item(hittite, None), item(troy, None))),
      Right(
        Map(
          item(hittite, None) -> Referable.Described(
            beckman,
            Some(Target.Label("Hittite texts")),
            Referable.State.Renamed(beckman)
          )
        )
      )
    )

  test("redirects are followed a bounded number of hops"):
    val chain = (1L to 40L).map(n => uid(n) -> uid(n + 1L)).toMap
    assertEquals(Referable.Records.followed(chain, uid(1L)), uid(17L))
    assertEquals(Referable.Records.followed(Map(uid(1L) -> uid(2L), uid(2L) -> uid(1L)), uid(1L)), uid(1L))

  test("an item is shown under its current key and title, else the label it was kept with"):
    val kept = item(hittite, Some(uid(1L)))
    val old = Some(Target.Label("old"))
    def shown(described: Referable.Described): Referable.Shown =
      Referable.Shown.of(kept, old, Map(kept -> described))
    assertEquals(Referable.Shown.of(kept, old, Map.empty), Referable.Shown(kept, old, Referable.State.Live))
    assertEquals(
      shown(Referable.Described(beckman, Some(Target.Label("Beckman")), Referable.State.Renamed(beckman))),
      Referable.Shown(item(beckman, Some(uid(1L))), Some(Target.Label("Beckman")), Referable.State.Renamed(beckman))
    )
    assertEquals(
      shown(Referable.Described(hittite, None, Referable.State.Deleted(removed))),
      Referable.Shown(kept, old, Referable.State.Deleted(removed))
    )

  test("a target that is no item is shown as kept"):
    val span = Target.Span(Period.from(start = Year(-1200L), end = Year(-1100L)).getOrElse(fail("a period")))
    assertEquals(
      Referable.Shown.of(span, Some(Target.Label("collapse")), Map.empty),
      Referable.Shown(span, Some(Target.Label("collapse")), Referable.State.Live)
    )
