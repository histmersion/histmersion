package com.histmersion
package server.views

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.research.articles.{Article, ArticleService, ResearchState, Slug}
import server.{OracleAnswer, ResearchOracle, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.identity.{Origin, Record}
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleSlugsSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)
  private def slugs: Vector[Slug] = Vector(
    Slug("zr_walls"),
    Slug("zr_messy"),
    Slug("zr_lost"),
    Slug("zr_kings"),
    Slug("zr_index"),
    Slug("zr_harbour"),
    Slug("zr_culture")
  )

  private def article(slug: Slug, index: Int): Article =
    Article(
      slug = slug,
      uid = Id.v7[Record](clock.instant(), Id.Random(high = 2L, low = index.toLong)),
      title = Article.Title("A synthetic article"),
      kind = Article.Kind.Concept,
      body = Article.Body("A reading."),
      summary = None,
      tags = Vector.empty,
      regions = Vector.empty,
      period = None,
      filter = None,
      reasons = Map.empty,
      creator = Creator.unrecorded,
      origin = Id.v7[Origin](clock.instant(), Id.Random(high = 2L, low = 20L)),
      created = None,
      updated = Article.Time.of(clock)
    )

  private def answer(role: Roles.Name, trusted: Vector[Access.Network]): (Int, String) =
    val state =
      ResearchState(
        articles = slugs.zipWithIndex.map((slug, index) => slug -> article(slug, index)).toMap,
        aliases = Map.empty,
        links = Set.empty,
        critiques = Vector.empty,
        versions = Vector.empty,
        issued = None
      )
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        trusted,
        role,
        articles = ArticleService.InMemory(SharedState(state))
      )
      .composition
    val served = composition.served.toList
    val options = composition.options
    Scope.supervised {
      val binding = summon[Scope].lending(
        NettySyncServer(options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(served)
          .start()
      )
      val backend = DefaultSyncBackend()
      try
        val response = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/article-slugs").send(backend)
        (response.code.code, response.body.fold(identity, identity))
      finally backend.close()
    }

  test("the composition's memory-backed slugs answer matches R0's unchanged article-slugs block"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback network"))
    val (status, body) = answer(TestResearchDefaults.owner, Vector(loopback))
    val expected =
      ResearchOracle.blocks("articles").find(_.heading == "== article slugs").getOrElse(fail("slugs block"))
    assertNoDiff(OracleAnswer(Map.empty).of(status, body), expected.body)

  test("slugs requires research.read for an authenticated reader and an anonymous caller"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback network"))
    assertEquals(answer(TestResearchDefaults.reader, Vector(loopback))._1, 403)
    assertEquals(answer(TestResearchDefaults.owner, Vector.empty)._1, 403)
