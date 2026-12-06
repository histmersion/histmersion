package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ReferableSuite extends FunSuite:
  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private def sources: Referable.InMemory =
    Referable.InMemory(Reference.Kind.Source, AtomicReference(Referable.Records.empty))

  private val hittite = Reference.Key("hittite2003")
  private val beckman = Reference.Key("beckman2003")
  private val troy = Reference.Key("troy")
  private val removed = Referable.Removed.of(Clock.fixed(Instant.parse("2026-12-04T11:00:00Z"), ZoneOffset.UTC))

  private def source(key: Reference.Key, id: Option[Id[Record]]): Reference =
    Reference(Reference.Kind.Source, key, id)

  final private class Owned(records: AtomicReference[Referable.Records]) extends Referable.Owner:
    def kind: Reference.Kind = Reference.Kind.Source

    def known(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, Referable.Known] =
      val kept = records.get()
      val aliases = kept.aliases.filter((former, _) => keys.contains(former))
      val wanted = keys ++ aliases.values
      Right(
        Referable.Known(
          live = kept.live.filter((key, record) => wanted.contains(key) || record.uid.exists(uids.contains)),
          aliases = aliases
        )
      )

  private def both(change: Referable.InMemory => Unit): (Referable, Referable) =
    val records = AtomicReference(Referable.Records.empty)
    val inMemory = Referable.InMemory(Reference.Kind.Source, records)
    change(inMemory)
    val kept = records.get()
    val fates = RecordService.InMemory(AtomicReference(Record.Fates(kept.redirects, kept.tombstones)))
    (inMemory, Referable.Recorded(Owned(records), fates))

  test("a record resolves by its key or an old one, with its uid, and nothing else resolves"):
    val referable = sources
    referable.put(hittite, Reference.Label("Hittite texts"), Some(uid(1L)))
    referable.rename(from = hittite, to = beckman)
    assertEquals(referable.resolve(Reference.Kind.Source, beckman), Right(Some(source(beckman, Some(uid(1L))))))
    assertEquals(referable.resolve(Reference.Kind.Source, hittite), Right(Some(source(hittite, Some(uid(1L))))))
    assertEquals(referable.resolve(Reference.Kind.Source, troy), Right(None))

  test("a record is described live, renamed, merged or deleted, by its uid where it has one"):
    val referable = sources
    referable.put(hittite, Reference.Label("Hittite texts"), Some(uid(1L)))
    referable.put(troy, Reference.Label("Troy"), Some(uid(2L)))
    referable.put(beckman, Reference.Label("Beckman"), Some(uid(3L)))
    val asked = Set(source(hittite, Some(uid(1L))), source(troy, Some(uid(2L))), source(beckman, Some(uid(3L))))
    referable.rename(from = hittite, to = Reference.Key("hittite2004"))
    referable.merge(from = troy, into = beckman)
    referable.delete(beckman, removed)
    assertEquals(
      referable.describe(asked),
      Right(
        Map(
          source(hittite, Some(uid(1L))) -> Referable.Described(
            Reference.Key("hittite2004"),
            Some(Reference.Label("Hittite texts")),
            Referable.State.Renamed(Reference.Key("hittite2004"))
          ),
          source(troy, Some(uid(2L))) -> Referable.Described(troy, None, Referable.State.Deleted(removed)),
          source(beckman, Some(uid(3L))) -> Referable.Described(beckman, None, Referable.State.Deleted(removed))
        )
      )
    )

  test("a merged record is described as the one it went into while that one lives"):
    val referable = sources
    referable.put(troy, Reference.Label("Troy"), Some(uid(2L)))
    referable.put(beckman, Reference.Label("Beckman"), Some(uid(3L)))
    referable.merge(from = troy, into = beckman)
    assertEquals(
      referable.describe(Set(source(troy, Some(uid(2L))))),
      Right(
        Map(
          source(troy, Some(uid(2L))) -> Referable.Described(
            beckman,
            Some(Reference.Label("Beckman")),
            Referable.State.MergedInto(source(beckman, Some(uid(3L))))
          )
        )
      )
    )

  test("a record without a uid is described by its key or an old key, and an unknown one not at all"):
    val referable = sources
    referable.put(hittite, Reference.Label("Hittite texts"), None)
    referable.rename(from = hittite, to = beckman)
    assertEquals(
      referable.describe(Set(source(hittite, None), source(troy, None))),
      Right(
        Map(
          source(hittite, None) -> Referable.Described(
            beckman,
            Some(Reference.Label("Hittite texts")),
            Referable.State.Renamed(beckman)
          )
        )
      )
    )

  test("redirects are followed a bounded number of hops"):
    val chain = (1L to 40L).map(n => uid(n) -> uid(n + 1L)).toMap
    assertEquals(Referable.Records.followed(chain, uid(1L)), uid(17L))
    assertEquals(Referable.Records.followed(Map(uid(1L) -> uid(2L), uid(2L) -> uid(1L)), uid(1L)), uid(1L))

  test("a record owner's known records and the identity's fates describe as the records in memory do"):
    val (inMemory, recorded) = both { referable =>
      referable.put(hittite, Reference.Label("Hittite texts"), Some(uid(1L)))
      referable.put(troy, Reference.Label("Troy"), Some(uid(2L)))
      referable.put(beckman, Reference.Label("Beckman"), Some(uid(3L)))
      referable.put(Reference.Key("amarna"), Reference.Label("Amarna"), None)
      referable.put(Reference.Key("gone"), Reference.Label("Gone"), Some(uid(4L)))
      referable.rename(from = hittite, to = Reference.Key("hittite2004"))
      referable.rename(from = Reference.Key("amarna"), to = Reference.Key("amarna1992"))
      referable.merge(from = troy, into = beckman)
      referable.delete(Reference.Key("gone"), removed)
    }
    val asked = Set(
      source(hittite, Some(uid(1L))),
      source(troy, Some(uid(2L))),
      source(beckman, Some(uid(3L))),
      source(Reference.Key("amarna"), None),
      source(Reference.Key("gone"), Some(uid(4L))),
      source(Reference.Key("never"), None)
    )
    assertEquals(recorded.describe(asked), inMemory.describe(asked))
    assertEquals(recorded.describe(asked).map(_.size), Right(5))
    Vector(hittite, Reference.Key("amarna"), beckman, Reference.Key("never")).foreach(key =>
      assertEquals(recorded.resolve(Reference.Kind.Source, key), inMemory.resolve(Reference.Kind.Source, key))
    )
