package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.sources.Samples
import domain.research.articles.{ArticleService, PostgresArticleRepository, WritingService}
import util.database.{Instance, TestDatabase}

final class PostgresApprovalEffectsSuite extends ApprovalEffectsContract:
  protected def withWorld[A](use: ApprovalEffectsContract.World => A): A =
    TestDatabase.scratch("approval-effects") { settings =>
      TestDatabase.opened(settings, Instance.Holder("approval-effects")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val sources = Samples.stored(database.transactor)
        val articles = ArticleService(database.transactor, PostgresArticleRepository())
        val writing = WritingService(
          ApprovalEffectsContract.writingSite(
            articles,
            sources,
            CitationService(
              database.transactor,
              PostgresEdgeRepository(),
              ApprovalEffectsContract.citationSite(sources)
            )
          )
        )
        use(
          ApprovalEffectsContract.World(
            ApprovalService(
              database.transactor,
              database.transactor,
              PostgresApprovalRepository(),
              ApprovalServiceContract.clock
            ),
            sources,
            articles,
            writing,
            database.transactor
          )
        )
      }
    }
