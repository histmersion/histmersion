package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.citations.CitationService
import domain.library.search.{Search, SearchService}
import domain.library.sources.SourceService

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
        val targets = article.body.withoutNotUsed.targets
        for
          filter <- Coverage.selecting(article.slug, recorded)
          selection <- site.search.selection(filter, site.most)
          linked <- site.sources.linked(targets.flatMap(_.citekey).toSet)
          resolve = (target: Article.Target) => target.citekey.flatMap(linked.get)
          cited = targets.flatMap(resolve).distinct
          inFilter <- site.search.membership(filter, cited.toSet)
          edges <- site.citations.disagreeing(cited.toSet)
          searches <- recorded.extraQueries.foldLeft[Either[Problems, Vector[Coverage.Search]]](Right(Vector.empty))(
            (done, query) =>
              done.flatMap(found =>
                site.search
                  .membership(Coverage.searching(query), cited.toSet)
                  .map(members =>
                    found :+ Coverage.Search(query, Coverage.Count.of(members.total), cited.filter(members.members))
                  )
              )
          )
          reasons <- site.articles.critiques(article.slug)
          ends = edges.flatMap(edge => Vector(edge.from, edge.to)).toSet
          known <- if ends.isEmpty then Right(Vector.empty) else site.sources.known(ends, Set.empty).map(_.sources)
        yield
          val units = article.body.units.map(unit => unit.targets.flatMap(resolve).toSet)
          val critiques = Critique.checklist(units, edges, reasons, known.map(source => source.citekey -> source).toMap)
          Some(
            Coverage.computed(
              article,
              recorded,
              Coverage.Read(
                selection = selection,
                inFilter = inFilter.members,
                cited = cited,
                edges = edges,
                searches = searches,
                critiques = critiques
              )
            )
          )
