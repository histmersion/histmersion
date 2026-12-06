package com.histmersion.server

import com.histmersion.config.library.LibraryConfig
import com.histmersion.config.settings.Layers
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.{Articles, CitationService, Edge, PostgresEdgeRepository}
import com.histmersion.domain.library.findings.{FindingService, PostgresFindingRepository}
import com.histmersion.domain.library.sources.{ArticleMentions, PostgresSourceRepository, Source, SourceService}
import com.histmersion.util.database.Database
import com.histmersion.util.identity.Ids
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Random
import munit.Assertions
import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.tapir.server.netty.sync.NettySyncServer

object LibraryOracleServer:
  def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  def settings: LibraryConfig =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def checks: LibraryConfig.Lint =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.checks(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def served[A](database: Database)(use: (SyncBackend, Int) -> A): A =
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
    val composition = TestComposition(bundled, Vector(loopback), TestComposition.owner)
      .serving(sources = sources, findings = findings, citations = citations)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(composition.served.toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try use(client, binding.port)
      finally client.close()
    }

  def stored(database: Database): SourceService =
    val library = settings
    SourceService(
      transactor = database.transactor,
      repository = PostgresSourceRepository(),
      site = SourceService.Site(
        clock = TestComposition.clock,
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
        ids = Ids(TestComposition.clock, Random(7)),
        origin = TestComposition.origin
      ),
      referrers = Source.Referrer.Registry.none
    )
