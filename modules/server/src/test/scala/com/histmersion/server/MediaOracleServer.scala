package com.histmersion
package server

import config.catalogue.EventsConfig
import config.http.HttpConfig
import config.settings.Layers
import domain.catalogue.events.{EventService, GeometryCodec}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.maptiles.{MapTileService, MvtWriter}
import domain.catalogue.places.PictureSiteService
import domain.catalogue.places.PostgresPictureSites
import domain.catalogue.places.{PictureEquivalentsService, PostgresPictureEquivalents}
import domain.catalogue.places.{Place, PlaceService, PostgresPlaceRepository}
import domain.kernel.entity.IdSource
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.ingest.ConversionService
import domain.library.sources.{
  LibraryLinkAliases,
  PostgresCoverSources,
  PostgresFigureSources,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Source
}
import domain.media.assets.AssetRepo
import domain.media.assets.IdentityService
import domain.media.assets.MediaRepo
import domain.media.assets.PictureService
import domain.media.assets.{
  AssetService,
  CatalogueTargetFacts,
  DisplayedRepo,
  DisplayService,
  IdentityStore,
  NewFigure,
  ReadService
}
import domain.media.assets.{CardRepo, CardService}
import domain.media.covers.{CoverCandidateStore, CoverService}
import domain.media.figures.{FigureStore, IllustrationService}
import domain.media.links.AssetLinkRepo
import domain.media.links.AssetLinkService
import domain.media.links.CatalogueLinkAliases
import domain.personal.{BookmarkService, PostgresBookmarkRepository}
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchLinkAliases}
import server.views.{ArticleReadable, ArticleReferable, PictureReferable}
import util.database.Database
import util.http.Http
import util.identity.{Ids, PostgresRecordRepository, RecordService}
import util.runtime.Live
import util.runtime.Scope
import util.settings.{Access, Roles}

import hearth.kindlings.optics.syntax.*
import munit.Assertions
import org.ekrich.config.ConfigFactory
import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.Interceptor
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Clock
import java.util.Random

object MediaOracleServer:
  def served[A](
      database: Database,
      clock: Clock = TestComposition.clock,
      ids: Option[IdSource] = None,
      extra: Vector[ServerEndpoint[Any, Identity]] = Vector.empty,
      observe: Option[ReadService -> ReadService] = None,
      interceptors: Vector[Interceptor[Identity]] = Vector.empty,
      thumbnails: Option[NewFigure.Thumbnails^] = None,
      role: Roles.Name = TestComposition.owner
  )(use: (SyncBackend, Int) -> A): A =
    val sources = LibraryOracleServer.stored(database, clock = clock)
    val facts = PostgresSourceFacts(PostgresSourceRepository())
    val site = AssetService.Site(clock, ids.getOrElse(Ids(clock, Random(71))), TestComposition.origin)
    val reads = ReadService(transactor = database.transactor, sources = facts, repository = MediaRepo())
    val identities = IdentityService(
      database.transactor,
      IdentityStore(),
      RecordService(database.transactor, PostgresRecordRepository())
    )
    val articles = ArticleService(database.transactor, PostgresArticleRepository())
    val owners = PersonalOwners
      .of(
        Vector(
          PersonalOwners.Targets.referable(PictureReferable(identities)),
          PersonalOwners.Targets.owned(Vector(Source.Referable(sources)), Vector(Source.Readable(sources))),
          PersonalOwners.Targets.owned(Vector(ArticleReferable(articles)), Vector(ArticleReadable(articles)))
        ),
        RecordService(database.transactor, PostgresRecordRepository())
      )
      .fold(problems => Assertions.fail(problems.toString), identity)
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(Assertions.fail("no network"))
    val eventSettings = EventsConfig
      .settings(ConfigFactory.parseString(LibraryOracleServer.bundled).resolve())
      .getOrElse(Assertions.fail("no event settings"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      role,
      articles = articles,
      tileService = Some(
        MapTileService(
          database.transactor,
          MapTilesComponents.repository(database.transactor, eventSettings),
          MvtWriter(),
          Live.fixed(TestComposition.tileSettings)
        )
      )
    ).serving(
      sources = sources,
      places = PlaceService(
        database.transactor,
        PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
        PlaceService.Site(TestComposition.tileSettings.modernFrom, Place.Search.Candidates(200))
      ),
      events = EventService(
        database.transactor,
        EventComponents.repository(eventSettings),
        LibraryEventSources.postgres(database.transactor),
        EventComponents.catalogueInfos(eventSettings),
        GeometryCodec(),
        clock
      ),
      storedCards = Some(
        CardService(
          database.transactor,
          CardRepo(),
          PictureEquivalentsService(database.transactor, PostgresPictureEquivalents())
        )
      ),
      storedBookmarks = Some(
        BookmarkService(
          database.transactor,
          PostgresBookmarkRepository(),
          BookmarkService.Site(clock, Ids(clock, Random(17)), TestComposition.origin, owners.referables)
        )
      ),
      findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
      citations = CitationService(
        database.transactor,
        PostgresEdgeRepository(),
        CitationService.Site(sources, Articles.none, Cited.Graph.Depth(2), Cited.Graph.Depth(4))
      ),
      storedAssets =
        Some(AssetService(transactor = database.transactor, sources = facts, site = site, repository = AssetRepo())),
      storedConversion = Some(
        ConversionService(database.transactor, sources, AssetService(database.transactor, AssetRepo(), facts, site))
      ),
      storedFigureLicences = Some(FigureStore(database.transactor, PostgresFigureSources(), clock)),
      storedCoverCandidates = Some(CoverCandidateStore(database.transactor, PostgresCoverSources())),
      storedIllustrations = Some(
        IllustrationService(
          database.transactor,
          AssetService(database.transactor, AssetRepo(), facts, site),
          PictureService(
            database.transactor,
            AssetRepo(),
            facts,
            CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites())),
            site
          ),
          DisplayService(
            database.transactor,
            AssetRepo(),
            DisplayedRepo(),
            facts,
            CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites())),
            site
          ),
          SourceIllustrations(sources)
        )
      ),
      storedCoverThumbnails = thumbnails,
      storedCovers = Some(
        CoverService(
          database.transactor,
          AssetService(database.transactor, AssetRepo(), facts, site),
          PictureService(
            database.transactor,
            AssetRepo(),
            facts,
            CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites())),
            site
          ),
          DisplayService(
            database.transactor,
            AssetRepo(),
            DisplayedRepo(),
            facts,
            CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites())),
            site
          )
        )
      ),
      storedAssetLinks = Some(
        AssetLinkService(
          transactor = database.transactor,
          sources = facts,
          aliases = ResearchLinkAliases(
            PostgresArticleRepository(),
            LibraryLinkAliases(
              PostgresSourceRepository(),
              CatalogueLinkAliases(PictureSiteService(database.transactor, PostgresPictureSites()))
            )
          ),
          site = site,
          repository = AssetLinkRepo()
        )
      ),
      storedMediaIdentity = Some(identities),
      storedMediaTransactions = Some(database.transactor),
      storedPictures = Some(
        PictureService(
          transactor = database.transactor,
          sources = facts,
          targets = CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites())),
          site = site,
          assets = AssetRepo()
        )
      ),
      storedMedia = Some(observe.fold(reads)(decorate => decorate(reads)))
    )
    Scope.supervisedWith(composition) {
      val options = composition.options
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(
          options.modify(_.interceptors).setTo(interceptors.reverseIterator.toList ::: options.interceptors),
          NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)
        )
          .host("127.0.0.1")
          .port(0)
          .addEndpoints((composition.served ++ composition.pages.endpoints ++ extra).toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try
        val settings = Layers
          .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
          .left
          .map(_.toString)
          .flatMap(layers => HttpConfig.settings(layers.resolved).left.map(_.toString))
          .fold(problem => Assertions.fail(problem), identity)
        Http.open(settings) {
          HttpReadiness
            .checked("127.0.0.1", binding.port)
            .fold(problems => Assertions.fail(problems.toString), identity)
        }
        use(client, binding.port)
      finally client.close()
    }
