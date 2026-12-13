package com.histmersion
package server

import domain.catalogue.places.PostgresPictureSites
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{AssetService, AssetStore, CatalogueTargetFacts, PictureStore, ReadStore}
import util.database.Database
import util.identity.Ids
import util.runtime.Scope
import util.settings.Access

import munit.Assertions
import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.Random

object MediaOracleServer:
  def served[A](database: Database)(use: (SyncBackend, Int) -> A): A =
    val sources = LibraryOracleServer.stored(database)
    val facts = PostgresSourceFacts(PostgresSourceRepository())
    val site = AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(71)), TestComposition.origin)
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(Assertions.fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).serving(
      sources = sources,
      findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
      citations = CitationService(
        database.transactor,
        PostgresEdgeRepository(),
        CitationService.Site(sources, Articles.none, Cited.Graph.Depth(2), Cited.Graph.Depth(4))
      ),
      storedAssets = Some(AssetStore(database.transactor, facts, site)),
      storedPictures =
        Some(PictureStore(database.transactor, facts, CatalogueTargetFacts(PostgresPictureSites()), site)),
      storedMedia = Some(ReadStore(database.transactor, facts))
    )
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try use(client, binding.port)
      finally client.close()
    }
