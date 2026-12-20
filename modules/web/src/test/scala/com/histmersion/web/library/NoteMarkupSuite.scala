package com.histmersion
package web.library

import api.personal.Note
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class NoteMarkupSuite extends FunSuite:
  test("notes render emphasis, code, lists, headings, quotes and source links"):
    val rendered = NoteMarkup
      .of(
        Note.Text(
          "# Heading\n\nCompare **Langgut** and *Smith* with `code`.\n\n- [[smith2001]]\n- a second item\n\n> a quote\n\n1. first\n2. second\n\n```\n<code>\n```"
        )
      )
      .markup
    assert(rendered.contains("<h1>Heading</h1>"))
    assert(rendered.contains("<strong>Langgut</strong>"))
    assert(rendered.contains("<em>Smith</em>"))
    assert(rendered.contains("<code>code</code>"))
    assert(rendered.contains("<ul>"))
    assert(rendered.contains("<ol>"))
    assert(rendered.contains("href=\"/source/smith2001\""), rendered)
    assert(rendered.contains("<blockquote>a quote</blockquote>"))
    assert(rendered.contains("&lt;code&gt;"))

  test("HTML and unsafe link schemes stay text"):
    val rendered = NoteMarkup
      .of(
        Note.Text(
          "<img src=x onerror=alert(1)> [click](javascript:bad) [relative](//example.test/a) [safe](https://example.test/a?x=1&y=2)"
        )
      )
      .markup
    assert(!rendered.contains("<img"))
    assert(!rendered.contains("href=\"javascript:"))
    assert(rendered.contains("href=\"//example.test/a\""), rendered)
    assert(rendered.contains("href=\"https://example.test/"), rendered)

  test("generated plain text keeps every character"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.alphaStr) { text =>
        val note = summon[DomValue[Note.Text]].read(text).toOption.get
        NoteMarkup.of(note).markup == (if text.isEmpty then "" else s"<p>$text</p>")
      }
    )
    assert(result.passed, result.status.toString)
