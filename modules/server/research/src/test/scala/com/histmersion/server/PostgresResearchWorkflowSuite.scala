package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.places.{PlaceScopeService, PostgresPlaceScopeRepository}
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.search.{PostgresSearchRepository, SearchService}
import domain.library.sources.Samples
import domain.research.articles.{ArticleService, PostgresArticleRepository, WritingService}
import domain.research.articles.review.{LedgerService, PostgresLedgerRepository}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresResearchWorkflowSuite
    extends ResearchWorkflowContract,
      ReviewWorkflowContract,
      CompileWorkflowContract,
      ProposeWorkflowContract,
      RunStartContract,
      ResearchKindsContract,
      AutopilotFactsContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A =
    TestDatabase.scratch("research_workflow") { settings =>
      TestDatabase.opened(settings, Instance.Holder("research-workflow")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val clock = LeaseServiceContract.moving
        val site = Carried.Site(clock, Ids(clock, Random(67)), here)
        val sources = Samples.stored(database.transactor)
        val articles = ArticleService(database.transactor, PostgresArticleRepository())
        val citations =
          CitationService(database.transactor, PostgresEdgeRepository(), ApprovalEffectsContract.citationSite(sources))
        use(
          ResearchWorkflowContract.World(
            storage = RunStorage
              .postgres(database.transactor, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
            sources = sources,
            articles = articles,
            writing = WritingService(ApprovalEffectsContract.writingSite(articles, sources, citations)),
            search = SearchService(
              transactor = database.transactor,
              repository = PostgresSearchRepository(),
              site = SearchService.Site(
                places = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
                snippet = TestResearchDefaults.searching.snippet.words,
                goals = _ => Right(Vector.empty)
              )
            ),
            approvals = ApprovalService(database.transactor, database.transactor, PostgresApprovalRepository(), clock),
            queues = QueueService(database.transactor, PostgresQueueRepository(), site),
            transaction = database.transactor,
            clock = clock,
            citations = citations,
            ledgers = LedgerService(database.transactor, PostgresLedgerRepository()),
            goals = GoalService(database.transactor, PostgresGoalRepository()),
            goalRecords = GoalRecordService(database.transactor, PostgresGoalRepository(), site),
            managers = ManagerService(
              database.transactor,
              PostgresManagerRepository(),
              KnownGoals.stored(database.transactor),
              clock
            ),
            master = MasterWaitingRuns.Postgres(database.transactor)
          )
        )
      }
    }
