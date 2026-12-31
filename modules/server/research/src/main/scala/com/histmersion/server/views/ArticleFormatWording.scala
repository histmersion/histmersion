package com.histmersion
package server.views

import api.library.formatting.{FormatIssue, FormatReport}
import api.research.articles.Audit
import domain.library.formatting.{Format, FormatWording}
import domain.research.articles.{AuditControllers, FormattingControllers}

final class ArticleFormatWording extends FormattingControllers.Wording, AuditControllers.Wording:
  def issue(issue: Format.Issue): FormatIssue = FormatWording.wire(issue)
  def fixed(field: Format.Field, applied: Format.Applied): FormatReport.Fixed = FormatWording.fixed(field, applied)
  def line(issue: Format.Issue): Audit.Detail = Audit.Detail.lift.carried(FormatWording.line(issue))
