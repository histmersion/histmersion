package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.worklists.QueueService
import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, FindingPlacements, Place, PlaceScopeService, PlaceService}
import domain.kernel.entity.Id
import domain.library.LibraryState
import domain.library.acquisition.{AssessmentService, CandidateService, WorklistService}
import domain.library.citations.CitationService
import domain.library.findings.FindingService
import domain.library.search.{Search, SearchService}
import domain.library.sources.{Samples, SourceService}
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}
import util.jobs.{Job, JobService}
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

import java.util.Random

final class InMemoryCurrencyWorkflowSuite extends CurrencyWorkflowContract, ArticleObjectivesContract:
  protected def withWorld[A](use: CurrencyWorkflowContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val library = memory.cell(LibraryState.empty)
    val catalogue = memory.cell(CatalogueState.empty)
    val sources = SourceService.InMemory(library, Samples.site.modify(_.clock).setTo(clock))
    val goalState = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val site = Carried.Site(clock, Ids(clock, Random(61)), TestComposition.origin)
    use(
      CurrencyWorkflowContract.World(
        storage = RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
        sources = sources,
        findings = FindingService.InMemory(library, sources),
        citations = CitationService.InMemory(library, CurrencyWorkflowContract.citationSite(sources)),
        search = SearchService.InMemory(
          library,
          memory.cell(Vector.empty),
          SearchService.Site(
            places = PlaceScopeService.InMemory(catalogue),
            snippet = Search.SnippetWords(10),
            goals = _ => Right(Vector.empty)
          )
        ),
        places = PlaceService.InMemory(
          catalogue,
          GeometryCodec(),
          GazetteerService.ToleranceKm(10.0),
          candidates = Place.Search.Candidates(200)
        ),
        gazetteer = GazetteerService.InMemory(catalogue, CurrencyWorkflowContract.gazetteerSite),
        assessments = AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), sources, clock),
        candidates = CandidateService.InMemory(memory.cell(CandidateService.State.empty), clock),
        jobs = JobService.InMemory(memory.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(91))),
        goals = GoalService.InMemory(goalState, identity, site),
        records = GoalRecordService.InMemory(goalState, identity, site),
        queues = QueueService.InMemory(memory.cell(Vector.empty), site),
        worklist = WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock),
        approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock),
        transaction = memory,
        clock = clock,
        placements =
          FindingPlacements.InMemory(catalogue, GeometryCodec(), Live.fixed(GazetteerService.ToleranceKm(10.0))),
        master = MasterWaitingRuns.Services(clock)
      )
    )
