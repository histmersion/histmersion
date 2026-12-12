package com.histmersion
package domain.research.articles

import api.kernel.Markdown
import api.research.articles.{Coverage as WireCoverage, Slug as WireSlug}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class ExportControllers(articles: ArticleService, coverage: CoverageService, notes: Article.Note.Format):
  def exported(asked: WireSlug): Either[Problems, Markdown] =
    for
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      current <- articles.canonical(slug)
      stored <- articles.load(current)
      found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
      covered <- coverage.of(found)
    yield Markdown.lift.carried(
      notes.written(
        Article.Note(
          article = found,
          generated =
            covered.map(value => Article.Body.lift.carried(WireCoverage.exported(CoverageControllers.wire(value))))
        )
      )
    )
