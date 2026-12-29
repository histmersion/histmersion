package com.histmersion
package web.time

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}

final class AgoLawSuite extends FunSuite:
  private val now = Instant.parse("2026-12-29T12:00:00Z")
  private val clock = Clock.fixed(now, ZoneOffset.UTC)

  test("master's wording at each step, read against a fixed clock"):
    assertEquals(Ago.since(now.minusSeconds(30), clock).phrase, "just now")
    assertEquals(Ago.since(now.minusSeconds(60), clock).phrase, "1 minute ago")
    assertEquals(Ago.since(now.minusSeconds(3 * 3600), clock).phrase, "3 hours ago")
    assertEquals(Ago.since(now.minusSeconds(86400), clock).phrase, "1 day ago")
    assertEquals(Ago.since(now.minusSeconds(13 * 86400), clock).phrase, "13 days ago")
    assertEquals(Ago.since(Instant.parse("2026-11-01T08:00:00Z"), clock).phrase, "2026-11-01")

  test("a time after now reads as just now"):
    assertEquals(Ago.since(now.plusSeconds(500), clock).phrase, "just now")

  test("older is never fewer units ago within the same unit"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.choose(0L, 86400L * 13), Gen.choose(0L, 86400L)) { (age, more) =>
        def count(phrase: String): Option[Long] = phrase.takeWhile(_.isDigit).toLongOption
        val younger = Ago.between(past = now.minusSeconds(age), now = now).phrase
        val older = Ago.between(past = now.minusSeconds(age + more), now = now).phrase
        younger.split(' ').lift(1) != older.split(' ').lift(1) ||
        count(younger).zip(count(older)).forall((y, o) => o >= y)
      }
    )
    assert(result.passed, result.status.toString)
