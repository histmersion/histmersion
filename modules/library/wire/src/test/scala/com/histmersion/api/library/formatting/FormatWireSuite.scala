package com.histmersion
package api.library.formatting

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import scala.util.Try

final class FormatWireSuite extends FunSuite:
  test("every formatting rule is its wire word and round trips"):
    assertEquals(FormatRule.values.length, 31)
    FormatRule.values.foreach { rule =>
      assertEquals(writeToString(rule), s"\"${rule.wire.shown}\"")
      assertEquals(readFromString[FormatRule](writeToString(rule)), rule)
    }
    assert(Try(readFromString[FormatRule]("\"unknown\"")).isFailure)

  private def issue(
      field: FormatIssue.Field,
      severity: FormatIssue.Severity,
      fix: Option[FormatIssue.Fix]
  ): FormatIssue =
    FormatIssue(
      rule = FormatRule.Emphasis,
      severity = severity,
      field = field,
      line = FormatIssue.Line(2),
      column = FormatIssue.Column(4),
      excerpt = FormatIssue.Excerpt("A ** bad** line."),
      message = FormatIssue.Message("markers show literally"),
      fix = fix
    )

  test("issue fields, severities, positions and optional fixes round trip"):
    FormatIssue.Field.values.foreach { field =>
      FormatIssue.Severity.values.foreach { severity =>
        Vector(None, Some(FormatIssue.Fix("remove the space"))).foreach { fix =>
          val found = issue(field, severity, fix)
          assertEquals(readFromString[FormatIssue](writeToString(found)), found)
        }
      }
    }

  test("reports preserve repairs and text, including empty collections"):
    val reports = Vector(
      FormatReport(FormatReport.Subject("zqformat2026_notes"), Vector.empty, Vector.empty, None),
      FormatReport(
        subject = FormatReport.Subject("zqformat2026_notes"),
        issues = Vector(issue(FormatIssue.Field.Notes, FormatIssue.Severity.Warning, None)),
        fixed = Vector(FormatReport.Fixed("notes: emphasis at line 2: remove the spaces inside the markers")),
        text = Some(FormatReport.Text("A **bad** line."))
      )
    )
    reports.foreach(report => assertEquals(readFromString[FormatReport](writeToString(report)), report))
    assertEquals(
      writeToString(reports.head),
      """{"subject":"zqformat2026_notes","issues":[],"fixed":[],"text":null}"""
    )
