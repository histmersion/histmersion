package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.catalogue.places.{
  FindingPlacements,
  Place,
  PlaceScopeService,
  PlaceService,
  PostgresPlaceRepository,
  PostgresPlaceScopeRepository
}
import domain.kernel.time.Year
import domain.library.acquisition.{
  AssessmentService,
  CandidateService,
  PostgresAssessmentRepository,
  PostgresCandidateRepository,
  PostgresWorklistRepository,
  WorklistService
}
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.search.{PostgresSearchRepository, Search, SearchService}
import domain.library.sources.{PostgresSourceRepository, Samples, Source, SourceService}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.jobs.{JobService, PostgresJobRepository}
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresCurrencyWorkflowSuite extends CurrencyWorkflowContract, ArticleObjectivesContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: CurrencyWorkflowContract.World => A): A =
    TestDatabase.scratch("currency_workflow") { settings =>
      TestDatabase.opened(settings, Instance.Holder("currency-workflow")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val clock = LeaseServiceContract.moving
        val site = Carried.Site(clock, Ids(clock, Random(61)), here)
        val sourceSite = Samples.site.modify(_.clock).setTo(clock).modify(_.origin).setTo(here)
        val sources =
          SourceService(database.transactor, PostgresSourceRepository(), sourceSite, Source.Referrer.Registry.none)
        use(
          CurrencyWorkflowContract.World(
            storage = RunStorage
              .postgres(database.transactor, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
            sources = sources,
            findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
            citations = CitationService(
              database.transactor,
              PostgresEdgeRepository(),
              CurrencyWorkflowContract.citationSite(sources)
            ),
            search = SearchService(
              database.transactor,
              PostgresSearchRepository(),
              SearchService
                .Site(
                  places = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
                  snippet = Search.SnippetWords(10),
                  goals = _ => Right(Vector.empty)
                )
            ),
            places = PlaceService(
              database.transactor,
              PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), Some(site)),
              PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
            ),
            gazetteer = GazetteerService(
              database.transactor,
              PostgresGazetteerRepository(Some(site)),
              CurrencyWorkflowContract.gazetteerSite
            ),
            assessments = AssessmentService(database.transactor, PostgresAssessmentRepository(), clock),
            candidates = CandidateService(database.transactor, PostgresCandidateRepository(), clock),
            jobs = JobService(database.transactor, PostgresJobRepository(), clock, Ids(clock, Random(91))),
            goals = GoalService(database.transactor, PostgresGoalRepository()),
            records = GoalRecordService(database.transactor, PostgresGoalRepository(), site),
            queues = QueueService(database.transactor, PostgresQueueRepository(), site),
            worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock),
            approvals = ApprovalService(database.transactor, database.transactor, PostgresApprovalRepository(), clock),
            transaction = database.transactor,
            clock = clock,
            placements = FindingPlacements(
              database.transactor,
              PostgresGazetteerRepository(),
              Live.fixed(GazetteerService.ToleranceKm(10.0))
            ),
            master = MasterWaitingRuns.Postgres(database.transactor)
          )
        )
      }
    }
