package com.histmersion
package server

import domain.catalogue.maptiles.MapTileService
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.Grant
import util.database.Writes
import util.runtime.{Periodic, Scope}
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.sql.SQLException
import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

final class BackgroundTickHttpSuite extends FunSuite:
  test("a failed tile rebuild is logged, degrades health, retries and recovers while HTTP keeps serving"):
    val attempts = AtomicInteger()
    val retrying = CountDownLatch(1)
    val release = CountDownLatch(1)
    val recovered = CountDownLatch(1)
    val stopped = CountDownLatch(1)
    val tiles = new MapTileService:
      def tile(query: MapTileService.Query)(using Granted.CatalogueRead): Either[Problems, MapTileService.Answer] =
        Right(MapTileService.Answer(Vector.empty, MapTileService.Etag("probe"), MapTileService.Status.Ok))

      def rebuild(using Granted.CatalogueWrite): Either[Problems, Unit] =
        attempts.incrementAndGet() match
          case 1 => throw SQLException("injected rebuild failure")
          case 2 =>
            retrying.countDown()
            release.await()
            Right(())
          case _ =>
            recovered.countDown()
            try CountDownLatch(1).await()
            finally stopped.countDown()
            Right(())
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      TestComposition.owner,
      tileService = Some(tiles)
    ).composition
    Scope.supervisedWith(composition, composition.log.periodic) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(composition.served.toList)
          .start()
      )
      Scope.retrying(Duration.ofMillis(1L), Writes.open, Periodic.Name("map-tiles")) {
        composition.authorizer.lend(Grant.CatalogueWrite, Principal.Local)(composition.mapTiles.current.rebuild).flatten
      }
      val client = DefaultSyncBackend()
      try
        assert(retrying.await(10L, TimeUnit.SECONDS), "the failed rebuild was never retried")
        val health = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/health").send(client)
        assertEquals(health.code.code, 200)
        assert(health.body.merge.contains("degraded"), health.body.merge)
        assert(health.body.merge.contains("map-tiles"), health.body.merge)
        assertEquals(basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/version").send(client).code.code, 200)
        composition.log.writer.round()
        val logged = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/log").send(client).body.merge
        assert(logged.contains("background.map-tiles"), logged)
        assert(logged.contains("ProblemRaised"), logged)
        release.countDown()
        assert(recovered.await(10L, TimeUnit.SECONDS), "the recovered tick never ran")
        val healthy = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/health").send(client)
        assertEquals(healthy.code.code, 200)
        assert(!healthy.body.merge.contains("degraded"), healthy.body.merge)
        assert(!healthy.body.merge.contains("map-tiles"), healthy.body.merge)
      finally
        release.countDown()
        client.close()
    }
    assert(stopped.await(10L, TimeUnit.SECONDS), "shutdown did not interrupt the rebuild")
