package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class PlanMergeSuite extends FunSuite:
  test("alias omissions compose associatively and combining the same omission is idempotent"):
    val created = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC))
    val first = PlanMerge.OmittedAlias(
      Entry.Name("entities/place-aliases.ndjson"),
      PlanRelabels.Label("old-place"),
      Id.of[Record](UUID(0L, 1L)),
      created
    )
    val second = PlanMerge.OmittedAlias(
      Entry.Name("entities/event-aliases.ndjson"),
      PlanRelabels.Label("old-event"),
      Id.of[Record](UUID(0L, 2L)),
      created
    )
    val alternatives = Vector(Vector.empty, Vector(first), Vector(second), Vector(first, second))
      .map(values => PlanMerge.empty.modify(_.omittedAliases).setTo(values))
    alternatives.foreach { one =>
      assertEquals(one.followedBy(one).omittedAliases, one.omittedAliases)
      alternatives.foreach { two =>
        alternatives.foreach { three =>
          assertEquals(
            one.followedBy(two).followedBy(three).omittedAliases,
            one.followedBy(two.followedBy(three)).omittedAliases
          )
        }
      }
    }
