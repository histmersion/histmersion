package com.histmersion
package server.views

import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.sources.Source as WireSource
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import api.research.resolve.Resolution
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers}
import domain.library.sources.{Source, SourceService}
import domain.research.articles.{ArticleService, Slug}

final class ResolveControllers(sources: SourceService, articles: ArticleService):
  def resolved(id: Resolution.Id): Either[Problems, Resolution] =
    for
      source <- Citekey.lift.parsed(id).toOption.fold(Right(None))(stored)
      article <- if source.nonEmpty then Right(None) else Slug.lift.parsed(id).toOption.fold(Right(None))(written)
    yield Resolution(id = id, source = source.map(ResolveControllers.wire), article = article)

  private def stored(citekey: Citekey): Either[Problems, Option[Source]] =
    sources
      .known(Set(citekey), Set.empty)
      .map(known =>
        val current = known.renamed.getOrElse(citekey, citekey)
        known.sources.find(_.citekey == current)
      )

  private def written(slug: Slug): Either[Problems, Option[Resolution.Article]] =
    for
      current <- articles.canonical(slug)
      found <- articles.refs(Set(current))
    yield found.headOption.map(ref =>
      Resolution.Article(slug = WireSlug.lift.carried(ref.slug), title = WireArticle.Title.lift.carried(ref.title))
    )

object ResolveControllers:
  def wire(source: Source): Resolution.Source =
    Resolution.Source(
      citekey = WireCitekey.lift.carried(source.citekey),
      doi = source.doi.map(WireSource.Doi.lift.carried(_)),
      authors = source.authors.map(WireSource.Author.lift.carried(_)),
      year = source.year.map(WireYear.lift.carried(_)),
      title = WireSource.Title.lift.carried(source.title),
      status = LibraryControllers.wire(source.status)
    )
