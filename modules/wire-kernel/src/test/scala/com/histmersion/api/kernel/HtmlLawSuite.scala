package com.histmersion.api.kernel

import com.histmersion.api.kernel.Html.html
import munit.FunSuite
import org.scalacheck.{Arbitrary, Gen, Prop, Test}

final class HtmlLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private val anyText: Gen[String] =
    Gen.oneOf(
      Arbitrary.arbitrary[String],
      Gen.listOf(Gen.oneOf("<", ">", "&", "\"", "'", "a", "&amp;")).map(_.mkString)
    )

  private def unescaped(markup: String): String =
    markup.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")

  test("spliced text never opens a tag, an attribute value or a character reference of its own"):
    holds(Prop.forAll(anyText) { text =>
      val markup = html"$text".markup
      !markup.exists(Set('<', '>', '"', '\'')) &&
      markup.split("&", -1).drop(1).forall(rest => List("amp;", "lt;", "gt;", "quot;", "#39;").exists(rest.startsWith))
    })

  test("spliced text reads back unchanged once unescaped"):
    holds(Prop.forAll(anyText)(text => unescaped(html"$text".markup) == text))

  test("the literal parts are markup, kept as written, and spliced Html is inserted as it is"):
    holds(Prop.forAll(anyText) { text =>
      val inner = html"<i>$text</i>"
      html"<p class='note'>$inner</p>".markup == s"<p class='note'><i>${Html.escaped(text)}</i></p>"
    })

  test("concatenation is associative, empty is its identity, and joined puts the separator between parts"):
    holds(Prop.forAll(anyText, anyText, anyText) { (a, b, c) =>
      val (x, y, z) = (html"$a", html"<b>$b</b>", html"$c")
      ((x ++ y) ++ z) == (x ++ (y ++ z)) && (Html.empty ++ x) == x && (x ++ Html.empty) == x &&
      Html.joined(List(x, y, z), html"<br>").markup == List(x, y, z).map(_.markup).mkString("<br>")
    })
