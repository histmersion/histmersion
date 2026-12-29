package com.histmersion
package server

import config.library.LibraryConfig
import config.settings.Layers
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.events.EventService
import domain.catalogue.gazetteer.{
  FindingCheckService,
  Gazetteer,
  GazetteerService,
  Geocode,
  PostgresFindingCheckRepository,
  PostgresGazetteerRepository
}
import domain.catalogue.places.{
  PlaceCheckService,
  PlaceScopeService,
  PostgresPlaceCheckRepository,
  PostgresPlaceScopeRepository
}
import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.checks.{CheckService, PostgresCheckRepository}
import domain.library.citations.{Articles, CitationService, Edge, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.formatting.MarkdownParser
import domain.library.query.QueryService
import domain.library.search.{GoalLinks, PostgresSearchRepository, SearchService}
import domain.library.sources.{
  ArticleMentions,
  AutomationSourceReferrer,
  MediaReferrer,
  PostgresSourceRepository,
  Source,
  SourceService
}
import domain.media.assets.{LicenceCheck, PostgresLicenceCheck}
import domain.media.links.PostgresMediaReferences
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
import util.data.exchange.Carried
import util.database.Database
import util.identity.{IdentityExchange, Ids, Origin, OriginService, PostgresIdentityExchange, PostgresOriginRepository}
import util.runtime.Scope
import util.settings.Access
import util.storage.Root

import munit.Assertions
import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Clock
import java.util.Random
import java.util.concurrent.TimeUnit

import scala.concurrent.duration.FiniteDuration

object LibraryOracleServer:
  def bundled: String = TestComposition.bundled

  def settings: LibraryConfig =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def netty: NettyConfig =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .map { layers =>
        val requestTimeout = FiniteDuration(
          layers.resolved.getLong("histmersion.server.request-timeout-seconds"),
          TimeUnit.SECONDS
        )
        Serving.netty.requestTimeout(requestTimeout).idleTimeout(requestTimeout)
      }
      .fold(problems => Assertions.fail(problems.toString), identity)

  def checks: LibraryConfig.Lint =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.checks(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def served[A](database: Database)(use: (SyncBackend, Int) -> A): A =
    served(database, LibraryOracleServer.Places.InMemory)(use)

  enum Places derives CanEqual:
    case InMemory, Stored

  def served[A](
      database: Database,
      places: Places,
      corpus: Option[Root] = None,
      events: Option[EventService] = None
  )(use: (SyncBackend, Int) -> A): A =
    val library = settings
    val sources = stored(database)
    val citations = CitationService(
      transactor = database.transactor,
      repository = PostgresEdgeRepository(),
      site = CitationService.Site(
        sources = sources,
        articles = Articles.Known(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls"))),
        depth = library.graph.depth,
        deepest = library.graph.maxDepth
      )
    )
    val findings = FindingService(
      transactor = database.transactor,
      repository = PostgresFindingRepository(),
      sources = sources
    )
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(Assertions.fail("no network"))
    database.queryAccess { reader =>
      val wired = TestComposition(
        bundled,
        Vector(loopback),
        TestComposition.owner,
        articles = ArticleService(database.transactor, PostgresArticleRepository())
      )
      val composition = wired
        .serving(
          events = events.getOrElse(TestComposition.events(wired.catalogue)),
          sources = sources,
          findings = findings,
          citations = citations,
          storedSourceChecks = Some(
            CheckService(
              transactor = database.transactor,
              repository = PostgresCheckRepository(),
              site = CheckService.Site(
                sources = sources,
                suggestions = checks.suggestions,
                budget = library.reindexChars,
                parser = MarkdownParser.tables
              )
            )
          ),
          storedLicences = Some(LicenceCheck(database.transactor, PostgresLicenceCheck())),
          storedFindingChecks = Some(
            FindingCheckService(
              database.transactor,
              PostgresFindingCheckRepository(),
              PostgresGazetteerRepository(),
              TestComposition.findingCheckSettings,
              TestComposition.clock
            )
          ),
          storedPlaceChecks = Some(
            PlaceCheckService(
              database.transactor,
              PostgresPlaceCheckRepository(),
              TestComposition.placeCheckSettings,
              TestComposition.clock
            )
          ),
          gazetteer = places match
            case Places.InMemory => TestComposition.gazetteer
            case Places.Stored   =>
              GazetteerService(
                database.transactor,
                PostgresGazetteerRepository(),
                GazetteerService.Site(
                  placeholderMin = Geocode.PlaceholderMin(4),
                  openStartWindowYears = Gazetteer.WindowYears(300),
                  pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
                  batch = GazetteerService.BatchSize(1000)
                )
              )
          ,
          sourceArticles = Articles.Known(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls"))),
          corpus = corpus,
          query = QueryService(reader, TestComposition.clock),
          search = SearchService(
            transactor = database.transactor,
            repository = PostgresSearchRepository(),
            site = SearchService.Site(
              places = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
              snippet = library.searching.snippet.words,
              goals = GoalLinks(GoalService(database.transactor, PostgresGoalRepository()))
            )
          )
        )
      Scope.supervisedWith(composition) {
        val binding = summon[Scope].lendingWith(composition)(
          NettySyncServer(composition.options, netty)
            .host("127.0.0.1")
            .port(0)
            .addEndpoints(composition.served.toList)
            .start()
        )
        val client = DefaultSyncBackend()
        try use(client, binding.port)
        finally client.close()
      }
    }

  def stored(
      database: Database,
      origin: Id[Origin] = TestComposition.origin,
      random: Random = Random(7),
      clock: Clock = TestComposition.clock
  ): SourceService =
    val library = settings
    val core = SourceService(
      transactor = database.transactor,
      repository = PostgresSourceRepository(Some(PostgresGazetteerRepository() -> GazetteerService.ToleranceKm(10.0))),
      site = SourceService.Site(
        clock = clock,
        passages = library.limits,
        fullText = library.fullTextChars,
        chunk = library.chunkChars,
        mentions = ArticleMentions.Known(
          Map(
            Citekey("zqalpha1990_tell") -> Vector(
              ArticleMentions.Mention(
                slug = ArticleMentions.Slug("zq_article"),
                title = Some(ArticleMentions.Title("Zq walls"))
              )
            )
          )
        ),
        ids = Ids(clock, random),
        origin = origin
      ),
      referrers = Source.Referrer.Registry(
        Vector(
          MediaReferrer(PostgresMediaReferences(), clock),
          ResearchReferrer(PostgresArticleRepository(), clock),
          AutomationSourceReferrer(
            GoalService.References(PostgresGoalRepository()),
            QueueService.Worklog(PostgresQueueRepository(), Carried.Site(clock, Ids(clock, random), origin)),
            clock
          )
        )
      )
    )
    IdentitySources(
      core,
      IdentityExchange(database.transactor, PostgresIdentityExchange()),
      database.transactor,
      OriginService(database.transactor, PostgresOriginRepository()),
      TestComposition.clock
    )
