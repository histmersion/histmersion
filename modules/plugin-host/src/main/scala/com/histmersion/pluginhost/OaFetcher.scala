package com.histmersion
package pluginhost
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.{Access, FetchedFile, WorkKey}
import com.histmersion.domain.library.Doi
import com.histmersion.domain.library.ArxivId
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait OaFetcher:
  def fetch(doi: Option[Doi], arxiv: Option[ArxivId]): Either[Problems, FetchedFile]

  def fetchLegal(doi: Option[Doi], arxiv: Option[ArxivId]): Either[Problems, FetchedFile] = fetch(doi, arxiv)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fetchWork(work: WorkKey, legalOnly: FetchChain.LegalOnly): Either[Problems, FetchedFile] =
    val doi = work.doi.map(d => Doi.assume(d.value))
    val arxiv = work.arxiv.map(a => ArxivId(a.value))
    if work.doi.isEmpty && work.arxiv.isEmpty then
      Left(Problem.NotFound.Copy(Problem.Raw(s"${FetchChain.describe(work)}"), Vector.empty))
    else if legalOnly.value then fetchLegal(doi, arxiv)
    else fetch(doi, arxiv)

  def fetchWorkExplained(work: WorkKey, legalOnly: FetchChain.LegalOnly): FetchChain.Outcome =
    FetchChain.Outcome(fetchWork(work, legalOnly), Nil)
