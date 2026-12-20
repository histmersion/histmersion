package com.histmersion
package web.kernel.route

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class HashedLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val piece: Gen[String] =
    Gen.oneOf(
      Gen.alphaNumChar.map(_.toString),
      Gen.oneOf("&", "=", "#", "%", "+", " ", "/", "?", ":", ",", "é", "中", "𝔄", "%20", "%E0")
    )

  private val text: Gen[String] = Gen.listOf(piece).map(_.mkString)

  private val entry: Gen[Hashed.Entry] =
    for
      key <- text
      value <- text
    yield Hashed.Entry(key = key, text = value)

  test("every list of entries reads back from its fragment, in its order, with or without the leading #"):
    holds(Prop.forAll(Gen.listOf(entry).map(_.toVector)) { entries =>
      val fragment = Hashed.fragment(entries)
      Hashed.entries(fragment) == entries && Hashed.entries(s"#$fragment") == entries
    })

  test("writing is deterministic and reading is idempotent"):
    holds(Prop.forAll(Gen.listOf(entry).map(_.toVector)) { entries =>
      val fragment = Hashed.fragment(entries)
      Hashed.fragment(Hashed.entries(fragment)) == fragment
    })

  test("a malformed or keyless pair is dropped, the rest kept"):
    assertEquals(
      Hashed.entries("#open=%E0%A4%A&x&open=about&&tab=%zz"),
      Vector(Hashed.Entry(key = "open", text = "about"))
    )
    assertEquals(Hashed.entries(""), Vector.empty)
    assertEquals(Hashed.entries("#"), Vector.empty)

  test("a plus reads as a space, as in links the earlier page wrote"):
    assertEquals(Hashed.entries("q=a+b%2Bc"), Vector(Hashed.Entry(key = "q", text = "a b+c")))
