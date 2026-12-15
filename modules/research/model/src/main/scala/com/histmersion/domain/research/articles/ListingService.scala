package com.histmersion
package domain.research.articles

import domain.automation.subjects.{Goal, Subject, SubjectService}
import domain.kernel.problem.Problems
import domain.library.search.SearchService

trait ListingService:
  def listed(asked: Listing.Asked): Either[Problems, Listing]

object ListingService:
  final case class Site(articles: ArticleService, search: SearchService, subjects: SubjectService)

  def apply(site: Site): ListingService = Implementation(site)

  final private class Implementation(site: Site) extends ListingService:
    def listed(asked: Listing.Asked): Either[Problems, Listing] = selected(site, asked)

  final class InMemory(site: Site) extends ListingService:
    def listed(asked: Listing.Asked): Either[Problems, Listing] = selected(site, asked)

  private def selected(site: Site, asked: Listing.Asked): Either[Problems, Listing] =
    asked.goal.flatMap(Goal.Slug.stated) match
      case Some(goal) =>
        for
          cited <- site.articles.cited
          links <- site.subjects.links(goal)
          targets = links.filter(_.kind == Goal.Link.Kind.Source).map(_.ref).toSet
          members <- site.search.membership(
            asked.sources,
            cited.filter(citekey => targets.contains(Subject.lift.carried(citekey))).toSet
          )
          found <- site.articles.listed(asked.query(Some(members.members)))
        yield found
      case None =>
        asked.sources.narrowing match
          case None         => site.articles.listed(asked.query(None))
          case Some(filter) =>
            for
              cited <- site.articles.cited
              members <- site.search.membership(filter, cited.toSet)
              found <- site.articles.listed(asked.query(Some(members.members)))
            yield found
