package com.histmersion
package server

import config.http.HttpConfig
import config.settings.Layers
import domain.catalogue.places.PostgresPictureSites
import domain.kernel.entity.IdSource
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.sources.{LibraryLinkAliases, PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{
  AssetService,
  AssetStore,
  CatalogueTargetFacts,
  IdentityStore,
  PictureStore,
  ReadService,
  ReadStore
}
import domain.media.links.{AssetLinkStore, CatalogueLinkAliases}
import domain.personal.{BookmarkService, PostgresBookmarkRepository}
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchLinkAliases}
import util.database.Database
import util.http.Http
import util.identity.{Ids, PostgresRecordRepository, RecordService}
import util.runtime.Scope
import util.settings.Access

import munit.Assertions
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
      interceptors: Vector[Interceptor[Identity]] = Vector.empty
  )(use: (SyncBackend, Int) -> A): A =
    val sources = LibraryOracleServer.stored(database)
    val facts = PostgresSourceFacts(PostgresSourceRepository())
    val site = AssetService.Site(clock, ids.getOrElse(Ids(clock, Random(71))), TestComposition.origin)
    val reads = ReadStore(database.transactor, facts)
    val identities = IdentityStore(database.transactor, PostgresRecordRepository())
    val articles = ArticleService(database.transactor, PostgresArticleRepository())
    val owners = PersonalOwners
      .of(sources, articles, identities, RecordService(database.transactor, PostgresRecordRepository()))
      .fold(problems => Assertions.fail(problems.toString), identity)
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(Assertions.fail("no network"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      TestComposition.owner,
      articles = articles
    ).serving(
      sources = sources,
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
      storedAssets = Some(AssetStore(database.transactor, facts, site)),
      storedAssetLinks = Some(
        AssetLinkStore(
          database.transactor,
          facts,
          ResearchLinkAliases(
            PostgresArticleRepository(),
            LibraryLinkAliases(PostgresSourceRepository(), CatalogueLinkAliases(PostgresPictureSites()))
          ),
          site
        )
      ),
      storedMediaIdentity = Some(identities),
      storedPictures =
        Some(PictureStore(database.transactor, facts, CatalogueTargetFacts(PostgresPictureSites()), site)),
      storedMedia = Some(observe.fold(reads)(decorate => decorate(reads)))
    )
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(
          interceptors.foldLeft(composition.options)((options, interceptor) => options.prependInterceptor(interceptor)),
          NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)
        )
          .host("127.0.0.1")
          .port(0)
          .addEndpoints((composition.served ++ extra).toList)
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
