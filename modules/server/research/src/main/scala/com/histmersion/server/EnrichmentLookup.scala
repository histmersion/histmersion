package com.histmersion
package server

import domain.automation.agents.RunService
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import domain.library.workflows.EnrichmentCheck
import domain.library.workflows.enrich.{Geography, Planner}
import domain.research.articles.{ArticleService, Slug}
import operations.grant.{Authorizer, Grant}

final class EnrichmentLookup(
    geography: Geography,
    sources: SourceService,
    articles: ArticleService,
    authorizer: Authorizer
) extends Planner.Lookup:
  def places(record: RunService.Record): Either[Problems, EnrichmentCheck.Places] = geography.checked(record)

  def links(record: RunService.Record): Either[Problems, EnrichmentCheck.Links] =
    authorizer.lend(Grant.LibraryRead, principal(record)) {
      new EnrichmentCheck.Links:
        def known(target: EnrichmentCheck.Text): EnrichmentCheck.Known =
          val source =
            Citekey.lift
              .parsed(target)
              .toOption
              .exists(key =>
                authorizer
                  .lend(Grant.LibraryRead, principal(record))(sources.current(key))
                  .flatten
                  .toOption
                  .flatten
                  .nonEmpty
              )
          val article = !source && Slug.lift
            .parsed(target)
            .toOption
            .exists(slug =>
              authorizer
                .lend(Grant.ResearchRead, principal(record))(articles.refs(Set(slug)))
                .flatten
                .toOption
                .exists(_.nonEmpty)
            )
          if source || article then EnrichmentCheck.Known.Yes else EnrichmentCheck.Known.No
    }

  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)
