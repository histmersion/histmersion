package com.histmersion
package server

import config.catalogue.{EventsConfig, MapTilesConfig, PlacesConfig}
import config.settings.{Layers, Ui}
import domain.catalogue.events.{EventImportService, EventJobs, EventsControllers, GeometryCodec}
import domain.catalogue.evidence.{EventLinkService, EventMatcher}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.maptiles.MapTileService
import domain.catalogue.places.CatalogueState
import domain.kernel.paging.Paging
import domain.library.search.Search
import domain.library.sources.{Body, Passages}
import util.database.SharedState
import util.identity.Ids
import util.runtime.Live

import org.ekrich.config.ConfigFactory

import java.util.Random

trait TestLibraryDefaults extends TestCatalogueDefaults:
  def passages: Passages.Limits =
    Passages.Limits(
      shown = Passages.Count(10),
      maxShown = Passages.Count(50),
      context = Body.Length(600),
      maxContext = Body.Length(3000),
      maxMatches = Passages.Count(10000),
      time = Passages.Millis(2000L)
    )

  def searching: Search.Limits = Search.Limits(
    page = Paging.Size(20),
    most = Paging.Size(500),
    snippet = Search.SnippetChars(240),
    points = Search.Points(4000)
  )

  def linkSettings: EventLinkService.Settings =
    val links = bundledEvents.links
    EventLinkService.Settings(
      weights = EventMatcher.Weights(
        km = EventMatcher.Weights.Km.lift.carried(links.km),
        years = EventMatcher.Weights.Years.lift.carried(links.years),
        name = EventMatcher.Weights.Name.lift.carried(links.nameWeight),
        finding = EventMatcher.Weights.Finding.lift.carried(links.findingWeight),
        minScore = EventMatcher.Weights.MinScore.lift.carried(links.minScore),
        minNameChars = EventMatcher.Weights.MinNameChars.lift.carried(links.minNameChars),
        maxCandidates = EventMatcher.Weights.MaxCandidates.lift.carried(links.maxCandidates),
        sourcesPerName = EventMatcher.Weights.SourcesPerName.lift.carried(links.sourcesPerName),
        nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lift.carried(links.nearFindings)
      ),
      passageTimeoutMs = Passage.Source.Search.TimeoutMs.lift.carried(passages.time)
    )

  def eventLinks(state: SharedState[CatalogueState]): EventLinkService =
    EventLinkService.InMemory(
      state,
      GeometryCodec(),
      settings = Live.fixed(linkSettings)
    )

  def eventJobs(state: SharedState[CatalogueState]): EventJobs^ =
    eventJobs(
      EventImportService.InMemory(
        state = state,
        geometry = GeometryCodec(),
        clock = clock,
        ids = Ids(clock, Random(67)),
        catalogues = EventComponents.catalogueInfos(bundledEvents)
      ),
      eventLinks(state)
    )

  def tileSettings: MapTileService.Settings =
    val config = ConfigFactory.parseString(bundled).resolve()
    val tiles = MapTilesConfig.settings(config).fold(p => throw AssertionError(p.toString), identity)
    val places = PlacesConfig.settings(config).fold(p => throw AssertionError(p.toString), identity)
    MapTilesComponents.settings(tiles, places).fold(p => throw AssertionError(p.toString), identity)

  def eventsLimits: EventsControllers.Limits =
    val layers = Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .fold(problem => throw AssertionError(problem), identity)
    val ui = Ui.of(layers.resolved).left.map(_.toString).fold(problem => throw AssertionError(problem), identity)
    val conf = EventsConfig
      .settings(layers.resolved)
      .left
      .map(_.toString)
      .fold(problem => throw AssertionError(problem), identity)
    EventsControllers.Limits(
      pageSize = EventsControllers.Limits.PageSize.lift.carried(searching.page),
      correctionsPageSize = EventsControllers.Limits.PageSize.lift.carried(conf.correctionsLimit),
      maxPage = EventsControllers.Limits.MaxPage.lift.carried(searching.most),
      fullSetMax = EventsControllers.Limits.FullSetMax.lift.carried(conf.fullSetMax),
      citingArticles = EventsControllers.Limits.CitingArticles.lift.carried(conf.citingArticles),
      mapLimit = EventsControllers.Limits.MapLimit.lift.carried(ui.events.mapLimit),
      outlineTolerance = EventsControllers.Limits.OutlineTolerance.lift.carried(ui.events.outlineToleranceDeg),
      leadsKm = EventsControllers.Limits.LeadsKm.lift.carried(conf.leads.km),
      leadsYears = EventsControllers.Limits.LeadsYears.lift.carried(conf.leads.years),
      nearby = EventComponents.nearby(conf)
    )

object TestLibraryDefaults extends TestLibraryDefaults
