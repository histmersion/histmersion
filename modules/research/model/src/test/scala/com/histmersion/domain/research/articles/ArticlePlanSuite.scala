package com.histmersion
package domain.research.articles

import domain.kernel.entity.Id
import util.data.exchange.Bundle

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticlePlanSuite extends FunSuite:
  private val at = Instant.parse("2026-01-02T03:04:05Z")
  private val time = Article.Time.of(Clock.fixed(at, ZoneOffset.UTC))
  private val base = ArticlePlan.Text(
    Article.Body("a\nb\nc"),
    Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  )
  private val left = ArticlePlan.Text(
    Article.Body("A\nb\nc"),
    Bundle.Digest("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
  )
  private val right = ArticlePlan.Text(
    Article.Body("a\nb\nC"),
    Bundle.Digest("cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc")
  )
  private val version = ArticlePlan.Version(Id.v7(at, Id.Random(high = 1L, low = 1L)), time, base)

  test("equal text, contained text, fast-forward and absent ancestry are distinct"):
    assertEquals(ArticlePlan(local = left, incoming = left, Vector.empty, Set.empty).outcome, ArticlePlan.Outcome.Same)
    assertEquals(
      ArticlePlan(local = left, incoming = base, Vector(version), Set.empty).outcome,
      ArticlePlan.Outcome.Keep
    )
    assertEquals(
      ArticlePlan(local = left, incoming = right, Vector.empty, Set(left.digest)).outcome,
      ArticlePlan.Outcome.Forward
    )
    assertEquals(
      ArticlePlan(local = left, incoming = right, Vector(version), Set.empty).outcome,
      ArticlePlan.Outcome.NoBase
    )

  test("a shared retained body enables clean and conflicting three-way decisions"):
    assertEquals(
      ArticlePlan(local = left, incoming = right, Vector(version), Set(base.digest)).outcome,
      ArticlePlan.Outcome.Merged(Article.Body("A\nb\nC"), base.digest)
    )
    val conflict = ArticlePlan.Text(
      Article.Body("other\nb\nc"),
      Bundle.Digest("dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd")
    )
    assertEquals(
      ArticlePlan(local = left, incoming = conflict, Vector(version), Set(base.digest)).outcome,
      ArticlePlan.Outcome.Conflict(
        base.digest,
        TextMerge(base = base.body, left = left.body, right = conflict.body).result
      )
    )

  test("tied history clocks have a unique UID tie-break independent of input order"):
    val another = ArticlePlan.Version(
      Id.v7(at, Id.Random(high = 1L, low = 2L)),
      time,
      ArticlePlan.Text(
        Article.Body("a\nb\ndifferent"),
        Bundle.Digest("eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee")
      )
    )
    val offered = Set(base.digest, another.text.digest)
    val result = ArticlePlan(local = left, incoming = right, Vector(version, another), offered).outcome
    assertEquals(ArticlePlan(local = left, incoming = right, Vector(another, version), offered).outcome, result)
    assertEquals(
      result,
      ArticlePlan.Outcome.Conflict(
        another.text.digest,
        TextMerge(base = another.text.body, left = left.body, right = right.body).result
      )
    )
