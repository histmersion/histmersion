package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.worklists.QueueService
import domain.catalogue.places.CatalogueState
import domain.library.LibraryState
import domain.library.citations.CitationService
import domain.library.search.SearchService
import domain.library.sources.{Samples, SourceService}
import domain.research.articles.{ArticleService, ResearchState, WritingService}
import domain.research.articles.review.LedgerService
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids, Record, RecordService}

import java.util.Random

final class InMemoryResearchWorkflowSuite
    extends ResearchWorkflowContract,
      ReviewWorkflowContract,
      CompileWorkflowContract,
      ProposeWorkflowContract,
      RunStartContract,
      ResearchKindsContract,
      AutopilotFactsContract:
  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val library = memory.cell(LibraryState.empty)
    val research = memory.cell(ResearchState.empty)
    val sources = SourceService.InMemory(library, Samples.site)
    val articles = ArticleService.InMemory(research)
    val citations = CitationService.InMemory(library, ApprovalEffectsContract.citationSite(sources))
    val writing = WritingService.InMemory(
      ApprovalEffectsContract.writingSite(articles, sources, citations),
      RecordService.InMemory(memory.cell(Record.Fates.none))
    )
    val site = Carried.Site(clock, Ids(clock, Random(67)), TestResearchDefaults.origin)
    val goalState = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    use(
      ResearchWorkflowContract.World(
        storage = RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
        sources = sources,
        articles = articles,
        writing = writing,
        search = SearchService.InMemory(
          state = library,
          placed = memory.cell(Vector.empty),
          site = SearchService.Site(
            places = TestResearchDefaults.placeScope(memory.cell(CatalogueState.empty)),
            snippet = TestResearchDefaults.searching.snippet.words,
            goals = _ => Right(Vector.empty)
          )
        ),
        approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock),
        queues = QueueService.InMemory(memory.cell(Vector.empty), site),
        transaction = memory,
        clock = clock,
        citations = citations,
        ledgers = LedgerService.InMemory(research),
        goals = GoalService.InMemory(goalState, identity, site),
        goalRecords = GoalRecordService.InMemory(goalState, identity, site),
        managers = ManagerService.InMemory(
          memory.cell(ManagerState.empty),
          ManagerService.Goals.over(GoalService.InMemory(goalState, identity, site)),
          clock
        ),
        master = MasterWaitingRuns.Services(clock)
      )
    )
