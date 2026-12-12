package com.histmersion
package server.views

import api.kernel.Html
import api.research.articles.{Article, Slug}
import domain.kernel.problem.Problems
import domain.library.page.SourcePage
import domain.library.sources.{Source, SourceService}
import domain.research.articles.{ArticleService, GetControllers, ReviewControllers}
import kernel.boundary.markdown.MarkdownHtml

final class ArticlePages(
    articles: ArticleService,
    sources: SourceService,
    get: GetControllers,
    reviews: ReviewControllers,
    prose: MarkdownHtml,
    resolver: Source.Doi.Resolver
):
  def page(slug: Slug, query: Option[SourcePage.Query]): Either[Problems, ArticlePages.Shown] =
    for
      shown <- get.get(slug, Article.Brief(literal = false))
      review <- reviews.review(shown.article.slug)
      page = ArticlePage(shown, Some(review))
      links <- ArticleLinks.read(page.targets, sources, articles)
    yield ArticlePages.Shown(
      title = shown.article.title,
      body = SourcePage.highlighted(page.drawn(links, prose, resolver), query)
    )

object ArticlePages:
  final case class Shown(title: Article.Title, body: Html)
