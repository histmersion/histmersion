package com.histmersion
package server.views

import api.data.checks.Lint
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.formatting.FormatMarkdown
import api.research.articles.Slug as WireSlug
import domain.kernel.problem.Problems
import domain.library.formatting.FormatControllers
import domain.research.articles.FormattingControllers
import operations.grant.{Authorizer, Grant}
import operations.registry.Caller
import util.data.checks.Subjects

final class LintSubjects(sources: FormatControllers, articles: FormattingControllers, authorizer: Authorizer)
    extends Subjects:
  def article(slug: Lint.Subject, repair: Lint.Repair, caller: Caller): Either[Problems, Markdown] =
    val asked = WireSlug.lift.carried(slug)
    repair
      .chosen(
        repairing = authorizer.lend(Grant.ResearchWrite, caller.principal)(articles.fix(asked, caller)),
        reading = authorizer.lend(Grant.ResearchRead, caller.principal)(articles.lint(asked))
      )
      .flatten
      .map(FormatMarkdown.report)

  def source(citekey: Lint.Subject, repair: Lint.Repair, caller: Caller): Either[Problems, Markdown] =
    val asked = WireCitekey.lift.carried(citekey)
    repair
      .chosen(
        repairing = authorizer.lend(Grant.LibraryWrite, caller.principal)(sources.fix(asked, caller)),
        reading = authorizer.lend(Grant.LibraryRead, caller.principal)(sources.lint(asked))
      )
      .flatten
      .map(FormatMarkdown.report)
