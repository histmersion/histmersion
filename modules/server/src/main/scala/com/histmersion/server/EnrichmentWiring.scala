package com.histmersion
package server

import api.library.agents.EnrichmentAnswer
import domain.automation.agents.RunSelection
import domain.automation.agents.generation.Canonical
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.models.JsonAnswer
import domain.automation.worklists.QueueService
import domain.catalogue.gazetteer.{GazetteerService, Geocode}
import domain.catalogue.places.{FindingPlacements, PlaceService}
import domain.library.acquisition.{Discovery, WorklistService}
import domain.library.sources.SourceService
import domain.library.workflows.{EnrichSource, WorkflowStorage}
import domain.library.workflows.enrich.{Geography, Planner, Services, Upstream}
import domain.research.articles.ArticleService
import operations.grant.Authorizer
import operations.registry.Answers
import util.database.Savepoints
import util.runtime.Live

import java.time.Clock

import scala.caps.SharedCapability

final class EnrichmentWiring(
    sources: SourceService,
    articles: ArticleService,
    gazetteer: GazetteerService,
    places: PlaceService,
    discovery: Discovery,
    worklist: WorklistService,
    queues: QueueService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    transaction: Savepoints,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[EnrichSource.Settings],
    placeholder: Live[Geocode.PlaceholderMin],
    selection: RunSelection,
    canonical: Canonical.Source,
    clock: Clock,
    placements: FindingPlacements
) extends SharedCapability:
  def program: EnrichSource =
    val codecs = WorkflowStorage.enrichment
    val geography = Geography(gazetteer, places, placeholder, authorizer)
    EnrichSource(
      Services(
        sources,
        placements,
        geography,
        discovery.publication,
        approvals,
        proposals,
        settlement,
        policy,
        worklist,
        queues,
        authorizer,
        answers,
        settings,
        transaction,
        clock
      ),
      Planner(
        canonical,
        Planner.classification(JsonAnswer.of[EnrichmentAnswer.Classification](Planner.classificationShape)),
        Planner.findings(JsonAnswer.of[EnrichmentAnswer.Findings](Planner.findingsShape)),
        Planner.notes(JsonAnswer.of[EnrichmentAnswer.Notes](Planner.notesShape)),
        codecs,
        settings,
        selection,
        EnrichmentLookup(geography, sources, articles, authorizer)
      ),
      Upstream(discovery, authorizer, settings),
      codecs
    )

object EnrichmentWiring:
  final case class Inputs(
      settings: Live[EnrichSource.Settings],
      placeholder: Live[Geocode.PlaceholderMin]
  )
