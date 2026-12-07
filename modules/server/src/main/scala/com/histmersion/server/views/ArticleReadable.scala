package com.histmersion.server.views

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.research.articles.{Article, ArticleService, Slug}
import com.histmersion.util.identity.{Readable, Reference}

final class ArticleReadable(articles: ArticleService) extends Readable:
  def kinds: Set[Reference.Kind] = Set(Reference.Kind.Article)

  def unread(
      kind: Reference.Kind,
      read: Set[Reference],
      page: Paging
  ): Either[Problems, Paging.Paged[Readable.Unread]] =
    if kind != Reference.Kind.Article then Right(Paging.Paged(Vector.empty, Paging.Total(0)))
    else
      val marked = read.filter(_.kind == Reference.Kind.Article)
      val keys = marked.flatMap(item => Slug.lift.parsed(item.key).toOption)
      articles
        .unread(Article.Read(keys, marked.flatMap(_.uid)), page)
        .map(found =>
          Paging.Paged(
            found.items.map(entry =>
              Readable.Unread(
                reference = Reference(Reference.Kind.Article, Reference.Key.lift.carried(entry.slug), Some(entry.uid)),
                title = Reference.Label.lift.carried(entry.title),
                authors = Vector.empty,
                year = None,
                status = None,
                period = entry.period
              )
            ),
            found.total
          )
        )
