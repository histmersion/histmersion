package com.histmersion
package server.views

import api.data.checks.Lint
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.formatting.FormatMarkdown
import api.research.articles.Slug as WireSlug
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.formatting.FormatControllers
import domain.research.articles.FormattingControllers
import operations.grant.{Authorizer, Grant}
import util.data.checks.Subjects

final class LintSubjects(sources: FormatControllers, articles: FormattingControllers, authorizer: Authorizer)
    extends Subjects:
  def article(slug: Lint.Subject, repair: Lint.Repair, principal: Principal): Either[Problems, Markdown] =
    val asked = WireSlug.lift.carried(slug)
    repair
      .chosen(
        repairing = authorizer.lend(Grant.ResearchWrite, principal)(articles.fix(asked)),
        reading = authorizer.lend(Grant.ResearchRead, principal)(articles.lint(asked))
      )
      .flatten
      .map(FormatMarkdown.report)

  def source(citekey: Lint.Subject, repair: Lint.Repair, principal: Principal): Either[Problems, Markdown] =
    val asked = WireCitekey.lift.carried(citekey)
    repair
      .chosen(
        repairing = authorizer.lend(Grant.LibraryWrite, principal)(sources.fix(asked)),
        reading = authorizer.lend(Grant.LibraryRead, principal)(sources.lint(asked))
      )
      .flatten
      .map(FormatMarkdown.report)
