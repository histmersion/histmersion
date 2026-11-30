package com.histmersion
package web.library
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.api.library.Ingest
import com.histmersion.web.ErrorLine
import com.histmersion.lint.{tolerated, LintRule}
object DoiIngest:
  private val DoiLink = "(?i)^(https?://)?(dx\\.)?doi\\.org/"
  private val Doi = "(?i)^10\\.\\d{4,9}/\\S+$"
  private val Arxiv = "(?i)^(arxiv:)?(\\d{4}\\.\\d{4,5}(v\\d+)?|[a-z-]+(\\.[a-z]{2})?/\\d{7}(v\\d+)?)$"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def request(typed: String): Either[Problem, Ingest.Request] =
    val t = typed.trim.replaceFirst(DoiLink, "").replaceFirst("(?i)^doi:\\s*", "")
    if t.isEmpty then
      Left(
        Problem.Unclassified(
          Legacy.Text("Type a DOI (e.g. 10.1017/S0003598X00000001) or an arXiv id (e.g. arxiv:2101.01234).")
        )
      )
    else if t.matches(Doi) then
      Right(Ingest.Request(id = Ingest.Request.Id(t), legalOnly = Ingest.Request.LegalOnly.LegalOnly))
    else if t.matches(Arxiv) then
      Right(
        Ingest.Request(
          id = Ingest.Request.Id(if t.toLowerCase(java.util.Locale.ROOT).startsWith("arxiv:") then t else s"arxiv:$t"),
          legalOnly = Ingest.Request.LegalOnly.LegalOnly
        )
      )
    else Left(Problem.Unclassified(Legacy.Text(s"“$typed” is neither a DOI (10.…/…) nor an arXiv id.")))
