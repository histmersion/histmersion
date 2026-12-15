package com.histmersion
package util.data.exchange

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class Diff3Suite extends FunSuite:
  private def merged(base: String, left: String, right: String): Diff3.Result =
    Diff3(base = Diff3.Text.read(base), left = Diff3.Text.read(left), right = Diff3.Text.read(right)).result

  test("independent changes retain blank lines and the final newline"):
    assertEquals(
      merged(base = "a\n\nb\n\nc\n", left = "a left\n\nb\n\nc\n", right = "a\n\nb\n\nc right\n").text,
      Some(Diff3.Text("a left\n\nb\n\nc right\n"))
    )

  test("different replacements expose the common base and both sides"):
    val result =
      merged(base = "Intro.\n\nMiddle.\n\nEnd.", left = "Intro.\n\nLeft.\n\nEnd.", right = "Intro.\n\nRight.\n\nEnd.")
    assertEquals(result.text, None)
    assertEquals(result.conflicts, Diff3.Conflicts(1))
    assertEquals(
      result.marked(left = Diff3.Name("here"), right = Diff3.Name("bundle")),
      Diff3.Text("Intro.\n\n<<<<<<< here\nLeft.\n||||||| base\nMiddle.\n=======\nRight.\n>>>>>>> bundle\n\nEnd.")
    )

  test("insertions and deletions at different positions combine"):
    assertEquals(
      merged(base = "a\nb\nc", left = "a\nx\nb\nc", right = "a\nb\nc\ny").text,
      Some(Diff3.Text("a\nx\nb\nc\ny"))
    )
    assertEquals(merged(base = "a\nb\nc\nd", left = "a\nc\nd", right = "a\nb\nc").text, Some(Diff3.Text("a\nc")))

  test("competing insertions retain an empty base rather than a blank line"):
    val result = merged(base = "a\nb", left = "a\nx\nb", right = "a\ny\nb")
    assertEquals(
      result.hunks,
      Vector(
        Diff3.Hunk.Agreed(Vector(Diff3.Line("a"))),
        Diff3.Hunk.Conflict(base = Vector.empty, left = Vector(Diff3.Line("x")), right = Vector(Diff3.Line("y"))),
        Diff3.Hunk.Agreed(Vector(Diff3.Line("b")))
      )
    )

  test("unchanged-side and identical-change laws hold for generated Unicode text"):
    val text = Gen.listOf(Gen.oneOf("", "a", "a", "é", "𐎀", "\r", "same")).map(_.mkString("\n"))
    val law = Prop.forAll(text, text) { (base, changed) =>
      merged(base = base, left = base, right = changed).text.contains(Diff3.Text.read(changed)) &&
      merged(base = base, left = changed, right = base).text.contains(Diff3.Text.read(changed)) &&
      merged(base = base, left = changed, right = changed).text.contains(Diff3.Text.read(changed))
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), law)
    assert(result.passed, result.toString)
