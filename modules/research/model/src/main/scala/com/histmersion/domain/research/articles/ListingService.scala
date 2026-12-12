package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.search.SearchService

trait ListingService:
  def listed(asked: Listing.Asked): Either[Problems, Listing]

object ListingService:
  final case class Site(articles: ArticleService, search: SearchService)

  def apply(site: Site): ListingService = Implementation(site)

  final private class Implementation(site: Site) extends ListingService:
    def listed(asked: Listing.Asked): Either[Problems, Listing] = selected(site, asked)

  final class InMemory(site: Site) extends ListingService:
    def listed(asked: Listing.Asked): Either[Problems, Listing] = selected(site, asked)

  private def selected(site: Site, asked: Listing.Asked): Either[Problems, Listing] =
    asked.sources.narrowing match
      case None         => site.articles.listed(asked.query(None))
      case Some(filter) =>
        for
          cited <- site.articles.cited
          members <- site.search.membership(filter, cited.toSet)
          found <- site.articles.listed(asked.query(Some(members.members)))
        yield found
