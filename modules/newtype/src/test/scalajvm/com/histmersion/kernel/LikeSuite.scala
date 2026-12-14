package com.histmersion
package kernel

import munit.FunSuite

final class LikeSuite extends FunSuite:
  test("like queries trim whitespace, keep SQL wildcards and escapes, and compare Unicode case"):
    val cases = Vector(
      (Like.Pattern("  Plan  "), Like.Pattern("The PLAN of a site"), true),
      (Like.Pattern("a_c"), Like.Pattern("a𐎀c"), true),
      (Like.Pattern("a_c"), Like.Pattern("ac"), false),
      (Like.Pattern("a%c"), Like.Pattern("a long gap c"), true),
      (Like.Pattern("a%c"), Like.Pattern("a long gap"), false),
      (Like.Pattern("a\\%c"), Like.Pattern("a%c"), true),
      (Like.Pattern("a\\%c"), Like.Pattern("abc"), false),
      (Like.Pattern("a\\_c"), Like.Pattern("a_c"), true),
      (Like.Pattern("Á"), Like.Pattern("á"), true),
      (Like.Pattern("i"), Like.Pattern("ı"), false),
      (Like.Pattern("i"), Like.Pattern("İ"), true),
      (Like.Pattern("İ"), Like.Pattern("i"), false),
      (Like.Pattern("σ"), Like.Pattern("ς"), false),
      (Like.Pattern("ẞ"), Like.Pattern("ß"), true),
      (Like.Pattern("%"), Like.Pattern(""), true),
      (Like.Pattern("   "), Like.Pattern("anything"), true)
    )
    cases.foreach { (query, value, expected) =>
      assertEquals(Like.of(query).forall(_.matches(value)), expected)
    }

  test("wildcards retry after literals and remain deterministic for repeated percent tokens"):
    val query = Like.of(Like.Pattern("a%%%b_c")).getOrElse(fail("no pattern"))
    assert(query.matches(Like.Pattern("aaabXc")))
    assert(!query.matches(Like.Pattern("abX")))
    assert(!query.matches(Like.Pattern("abXXc")))

  test("C collation folds ASCII without changing non-ASCII letters"):
    val cases = Vector(
      (Like.Pattern("PLAN"), Like.Pattern("plan.png"), true),
      (Like.Pattern("Á"), Like.Pattern("á.png"), false),
      (Like.Pattern("i"), Like.Pattern("İ.png"), false),
      (Like.Pattern("ẞ"), Like.Pattern("ß.png"), false)
    )
    cases.foreach { (query, value, expected) =>
      assertEquals(Like.of(query, Like.Folding.Ascii).forall(_.matches(value)), expected)
    }
