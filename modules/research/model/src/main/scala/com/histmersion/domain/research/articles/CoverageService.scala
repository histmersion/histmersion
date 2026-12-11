package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.CitationService
import domain.library.search.{Search, SearchService}
import domain.library.sources.SourceService

import scala.annotation.tailrec

trait CoverageService:
  def of(article: Article): Either[Problems, Option[Coverage]]

object CoverageService:
  final case class Site(
      articles: ArticleService,
      sources: SourceService,
      search: SearchService,
      citations: CitationService,
      most: Search.Selection.Most
  )

  def apply(site: Site): CoverageService = Implementation(site)

  final private class Implementation(site: Site) extends CoverageService:
    def of(article: Article): Either[Problems, Option[Coverage]] = covered(site, article)

  final class InMemory(site: Site) extends CoverageService:
    def of(article: Article): Either[Problems, Option[Coverage]] = covered(site, article)

  private def covered(site: Site, article: Article): Either[Problems, Option[Coverage]] =
    article.filter match
      case None           => Right(None)
      case Some(recorded) =>
        for
          filter <- Coverage.selecting(article.slug, recorded)
          selection <- site.search.selection(filter, site.most)
          read <- CritiqueService.read(site.sources, site.citations, article)
          inFilter <- site.search.membership(filter, read.cited.toSet)
          searches <- searched(site.search, recorded.extraQueries.toList, read.cited, Vector.empty)
          critiques <- CritiqueService.checklist(site.articles, site.sources, article, read)
        yield Some(
          Coverage.computed(
            article,
            recorded,
            Coverage.Read(
              selection = selection,
              inFilter = inFilter.members,
              cited = read.cited,
              edges = read.edges,
              searches = searches,
              critiques = critiques
            )
          )
        )

  @tailrec
  private def searched(
      search: SearchService,
      queries: List[Article.Filter.Query],
      cited: Vector[Citekey],
      done: Vector[Coverage.Search]
  ): Either[Problems, Vector[Coverage.Search]] =
    queries match
      case Nil           => Right(done)
      case query :: rest =>
        search.membership(Coverage.searching(query), cited.toSet) match
          case Left(problems) => Left(problems)
          case Right(members) =>
            val found = Coverage.Search(query, Coverage.Count.of(members.total), cited.filter(members.members))
            searched(search, rest, cited, done :+ found)
