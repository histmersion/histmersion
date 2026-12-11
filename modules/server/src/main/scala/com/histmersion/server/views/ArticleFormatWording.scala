package com.histmersion
package server.views

import api.library.formatting.{FormatIssue, FormatReport}
import domain.library.formatting.{Format, FormatWording}
import domain.research.articles.FormattingControllers

final class ArticleFormatWording extends FormattingControllers.Wording:
  def issue(issue: Format.Issue): FormatIssue = FormatWording.wire(issue)
  def fixed(field: Format.Field, applied: Format.Applied): FormatReport.Fixed = FormatWording.fixed(field, applied)
