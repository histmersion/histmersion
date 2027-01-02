package com.histmersion
package server

import config.database.DatabaseConfig
import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.catalogue.events.{EventImportService, GeometryCodec, PostgresEventImportRepository}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.periods.PeriodService
import domain.catalogue.places.{
  CatalogueState,
  Place,
  PlaceScopeService,
  PlaceService,
  PostgresPlaceRepository,
  PostgresPlaceScopeRepository
}
import domain.kernel.entity.IdSource
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import util.database.{Database, Instance, SharedState}
import util.http.{Http, Response, Status}
import util.plugins.{PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.Content

import org.ekrich.config.{ConfigFactory, ConfigValueFactory}
import scribe.Logger
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration
import java.util.concurrent.TimeUnit

import scala.concurrent.duration.Duration as ScalaDuration
import scala.io.{Source, StdIn}

object CopyCatalogue:
  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  def run(databaseName: String, port: Int): Unit =
    require(databaseName.matches("histmersion_m6copy_[a-z]+_test"))
    require(port >= 1024 && port <= 65535 && !Set(5432, 55473, 55573).contains(port))
    val config = ConfigFactory
      .parseResources("reference.conf")
      .withValue(
        "histmersion.db.url",
        ConfigValueFactory.fromAnyRef(s"jdbc:postgresql://127.0.0.1:55473/$databaseName")
      )
      .withValue("histmersion.db.user", ConfigValueFactory.fromAnyRef("histmersion"))
      .withValue("histmersion.db.password", ConfigValueFactory.fromAnyRef(""))
      .withValue("histmersion.db.instance-lock-server", ConfigValueFactory.fromAnyRef(Int.box(port)))
      .resolve()
    val settings = DatabaseConfig.settings(config).toOption.get
    val _ = Database
      .open(settings, Instance.Holder("m6-copy-proof")) { database =>
        val _ = database.migrate().fold(problems => throw IllegalStateException(problems.toString), identity)
        serve(database, port)
      }
      .fold(problems => throw IllegalStateException(problems.toString), identity)

  private def serve(database: Database, port: Int): Unit = Scope.supervised {
    val outbound = Http.scripted(request =>
      val url = request.url.shown
      val body = if url.contains("GVP-VOTW") then CatalogueOracle.gvpFixture
      else if url.contains("wbgetentities") then resource("events/copy-names.json")
      else if url.contains("sparql") then resource("events/wikidata_siege.json")
      else throw IllegalStateException("unexpected copy-proof upstream")
      Right(Response(Status(200), Vector.empty, Content.utf8(body)))
    )
    val layers = Layers
      .of(
        resource("reference.conf"),
        Layers.UserFile(
          path = None,
          text =
            Some("histmersion.events.gvp.request-interval-ms = 0\nhistmersion.events.wikidata.request-interval-ms = 0")
        ),
        Map.empty
      )
      .toOption
      .get
    val pluginSettings = PluginHostConfig.settings(layers.resolved).toOption.get
    val generation = PluginBoot(
      getClass.getClassLoader,
      pluginSettings,
      Map.empty,
      TestResearchDefaults.clock,
      IdSource.counting(TestResearchDefaults.clock.instant())
    )
      .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using outbound)
    val catalogues = RegisteredCatalogues(
      Live.fixed(generation),
      Guarded(Duration.ofSeconds(5L), TestResearchDefaults.clock, ProviderCalled.Journal.none),
      outbound,
      TestResearchDefaults.clock,
      Live.fixed(TestResearchDefaults.bundledEvents.wikidata)
    )
    val events = EventComponents.postgres(
      database.transactor,
      TestResearchDefaults.clock,
      LibraryEventSources.postgres(database.transactor)
    )(TestResearchDefaults.bundledEvents)
    val repository = EventComponents.repository(TestResearchDefaults.bundledEvents)
    val jobs = TestResearchDefaults.eventJobs(
      EventImportService(
        database.transactor,
        PostgresEventImportRepository(repository),
        GeometryCodec(),
        TestResearchDefaults.clock
      ),
      TestResearchDefaults.eventLinks(SharedState(CatalogueState.empty)),
      catalogues
    )
    val places = PlaceService(
      database.transactor,
      PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
      PlaceService.Site(Year(1500L), Place.Search.Candidates(200))
    )
    val network = Access.Written("127.0.0.0/8").network.get
    val boot =
      TestResearchComposition.Boot("histmersion.server.port = 8000", Vector(network), TestResearchDefaults.owner)
    val composition = boot.over(
      boot.part.composition(
        places = places,
        placesLimits = TestResearchDefaults.placesLimits,
        periods = PeriodService.InMemory(SharedState(PeriodService.State(Vector.empty, Map.empty))),
        periodsSources = TestResearchDefaults.noPeriodsSources,
        gazetteer = TestResearchDefaults.gazetteer,
        gazetteerFiles = TestResearchDefaults.gazetteerFiles,
        gazetteerLimits = TestResearchDefaults.gazetteerLimits,
        gazetteerSettings = TestResearchDefaults.gazetteerSettings,
        events = events,
        placeScope = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
        eventJobs = jobs
      )
    )
    val options = composition.options
    val served = composition.served.toList
    val requestTimeout = ScalaDuration(
      layers.resolved.getLong("histmersion.server.request-timeout-seconds"),
      TimeUnit.SECONDS
    )
    val server =
      NettySyncServer(options, NettyConfig.default.requestTimeout(requestTimeout).idleTimeout(requestTimeout))
        .host("127.0.0.1")
        .port(port)
    val binding = summon[Scope].lending(server.addEndpoints(served).start())
    Logger.root.info(s"M6 ready ${binding.port}")
    var line = Option(StdIn.readLine())
    while line.isDefined do
      if line.contains("drain") then
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
        val answer = composition.eventsRunner.drain()
        Logger.root.info(s"M6 drained ${answer.isRight}")
      else throw IllegalArgumentException("unknown copy-proof instruction")
      line = Option(StdIn.readLine())
  }
