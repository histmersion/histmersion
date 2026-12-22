package com.histmersion
package domain.library.page

import api.kernel.Html
import api.kernel.Html.html
import api.kernel.style.Class
import api.library.Citekey
import api.library.formatting.FormatIssue
import kernel.boundary.text.Show.shown

final case class SourceNotice(issues: Vector[FormatIssue], citekey: Citekey):
  def drawn: Html =
    if issues.isEmpty then Html.empty
    else
      val level = if issues.exists(_.severity == FormatIssue.Severity.Error) then Class.HasErrors else Class.HasWarnings
      val items = issues.map { issue =>
        val severity = if issue.severity == FormatIssue.Severity.Error then Class.FiError else Class.FiWarning
        val field = issue.field match
          case FormatIssue.Field.Body    => ""
          case FormatIssue.Field.Summary => "summary, "
          case FormatIssue.Field.Notes   => "notes, "
        val excerpt =
          if issue.excerpt.shown.isEmpty then Html.empty
          else html""" <code${Html.classes(Class.FiExcerpt)}>${issue.excerpt.shown}</code>"""
        val rule = issue.rule.wire.shown.replace('-', ' ')
        html"""<li${Html.classes(Class.Fi, severity)}><span${Html.classes(
            Class.FiWhere
          )}>${field}line ${issue.line.shown}</span> """ ++
          html"""<span${Html.classes(Class.FiRule)}>$rule</span> — ${issue.message.shown}$excerpt</li>"""
      }
      val fixable = issues.count(_.fix.nonEmpty)
      val tip =
        if fixable == 0 then Html.empty
        else
          val which = if fixable == issues.size then "all of them" else s"${fixable.toString} of them"
          html"""<p${Html.classes(
              Class.FiTip
            )}><code>histmersion lint --source ${citekey.shown} --fix</code> repairs $which without changing a word.</p>"""
      val counted = s"${issues.size.toString} formatting ${if issues.size == 1 then "problem" else "problems"}"
      html"""<details${Html.classes(
          Class.FormatNotice,
          level
        )}><summary>These notes may not display correctly: $counted</summary>""" ++
        html"""<ul${Html.classes(Class.FormatIssues)}>${Html.joined(items, Html.empty)}</ul>$tip</details>"""
