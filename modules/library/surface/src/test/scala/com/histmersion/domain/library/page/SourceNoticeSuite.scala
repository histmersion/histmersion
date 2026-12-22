package com.histmersion
package domain.library.page

import api.library.Citekey
import api.library.formatting.{FormatIssue, FormatRule}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SourceNoticeSuite extends FunSuite:
  private def warning: FormatIssue = FormatIssue(
    rule = FormatRule.HtmlTag,
    severity = FormatIssue.Severity.Warning,
    field = FormatIssue.Field.Summary,
    line = FormatIssue.Line(2),
    column = FormatIssue.Column(1),
    excerpt = FormatIssue.Excerpt("<script>alert(1)</script>"),
    message = FormatIssue.Message("A <tag> will be hidden."),
    fix = None
  )

  test("clean notes contribute no markup"):
    assertEquals(SourceNotice(Vector.empty, Citekey("zz_notes")).drawn.markup, "")

  test("warnings show their location and escaped wording without a repair tip"):
    val body = SourceNotice(Vector(warning), Citekey("zz_notes")).drawn.markup
    assert(body.contains("has-warnings"), body)
    assert(body.contains("1 formatting problem</summary>"), body)
    assert(body.contains("summary, line 2"), body)
    assert(body.contains("&lt;script&gt;"), body)
    assert(body.contains("A &lt;tag&gt; will be hidden."), body)
    assert(!body.contains("fi-tip"), body)

  test("an error dominates warnings and the repair tip counts only fixable problems"):
    val error = warning
      .modify(_.severity)
      .setTo(FormatIssue.Severity.Error)
      .modify(_.field)
      .setTo(FormatIssue.Field.Notes)
      .modify(_.fix)
      .setTo(Some(FormatIssue.Fix("Remove the escapes")))
    val body = SourceNotice(Vector(warning, error), Citekey("zz_notes")).drawn.markup
    assert(body.contains("has-errors"), body)
    assert(body.contains("2 formatting problems</summary>"), body)
    assert(body.contains("repairs 1 of them"), body)
    assert(body.contains("notes, line 2"), body)
