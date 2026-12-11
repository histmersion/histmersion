package com.histmersion
package api.library.formatting

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

object FormatMarkdown:
  private def line(issue: FormatIssue): String =
    val severity = issue.severity match
      case FormatIssue.Severity.Error   => "error"
      case FormatIssue.Severity.Warning => "warning"
    val field = issue.field match
      case FormatIssue.Field.Body    => "body"
      case FormatIssue.Field.Summary => "summary"
      case FormatIssue.Field.Notes   => "notes"
    val excerpt = if issue.excerpt.shown.isEmpty then "" else s" · `${issue.excerpt.shown.replace('`', '\'')}`"
    val fix = issue.fix.fold("")(repair => s" · fix: ${repair.shown}")
    s"$field L${issue.line.shown}:${issue.column.shown} $severity ${issue.rule.wire.shown} — ${issue.message.shown}$excerpt$fix"

  private def problems(count: Int): String = s"$count formatting problem${if count == 1 then "" else "s"}"

  def notice(issues: Vector[FormatIssue]): Markdown = Markdown.lines(Vector(noticed(issues)))

  private def noticed(issues: Vector[FormatIssue]): String =
    if issues.isEmpty then ""
    else
      val errors = issues.count(_.severity == FormatIssue.Severity.Error)
      val head = s"## Formatting: ${problems(issues.size)}" +
        (if errors > 0 then s" ($errors will not display as intended)" else "")
      val tip = if issues.exists(_.fix.nonEmpty) then
        "\n\n_Repairs marked `fix:` are applied by `histmersion article lint <slug> --fix` / `lint --source <citekey> --fix`._"
      else ""
      s"\n\n$head\n\n${issues.map(issue => s"- ${line(issue)}").mkString("\n")}$tip"

  def report(report: FormatReport): Markdown =
    val fixed = if report.fixed.isEmpty then ""
    else report.fixed.map(done => s"- fixed: ${done.shown}").mkString("", "\n", "\n\n")
    val text = if report.issues.isEmpty then s"$fixed### ${report.subject.shown}: no formatting problems"
    else
      val errors = report.issues.count(_.severity == FormatIssue.Severity.Error)
      val warnings = report.issues.size - errors
      s"$fixed### ${report.subject.shown}: ${problems(report.issues.size)} ($errors error(s), $warnings warning(s))\n\n" +
        report.issues.map(issue => s"- ${line(issue)}").mkString("\n")
    Markdown.lines(Vector(text))
