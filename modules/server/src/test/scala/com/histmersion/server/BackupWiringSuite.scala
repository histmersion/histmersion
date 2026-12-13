package com.histmersion
package server

import api.data.backup.Backup as WireBackup
import api.data.backup.BackupOperations
import config.settings.Layers
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.data.backup.{Backup, BackupControllers, LiveArchives}
import util.database.TestDatabase
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Plan, Response, Scope}
import util.settings.Access
import util.storage.{Content, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration

final class BackupWiringSuite extends FunSuite:
  test("completed backup status retains every pruning problem at the wire boundary"):
    val result = Backup.Result(
      Backup.File("fixture.dump"),
      Backup.Bytes(5L),
      Backup.Digest("0000000000000000000000000000000000000000000000000000000000000000"),
      Backup.Elapsed(0L),
      Vector.empty,
      Vector(NonEmptyVector.of(Backup.Refused.Interrupted, Backup.Refused.Busy))
    )
    val activity = new Backup.Activity:
      def start(now: Backup.Time, keep: Backup.Keep, waitForRequest: Duration)(using
          granted: Granted.SettingsWrite
      ): Either[Problems, Backup.Status] =
        val _ = (now, keep, waitForRequest, granted)
        Right(Backup.Status.Done(result))
      def status()(using granted: Granted.SettingsRead): Option[Backup.Status] =
        val _ = granted
        Some(Backup.Status.Done(result))
    val wiring = TestComposition.backups
    val controllers =
      BackupControllers(wiring.service, activity, wiring.settings, TestComposition.clock, ServerAnswers())
    val found = controllers
      .status()(using Granted.SettingsRead(Principal.Local))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(found.state, WireBackup.State.Done)
    assertEquals(
      found.problems.toVector.flatMap(_.toVector).map(_.text.shown),
      Vector("the backup was interrupted", "a backup is still running")
    )

  test("the production settings graph publishes all backup settings and chunk bounds atomically"):
    TestDatabase.scratch("m8_backup_wiring") { database =>
      given Http = TestComposition.offline
      val before = Layers
        .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
        .fold(problem => fail(problem.toString), identity)
      val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
      val configured = BackupWiring
        .nodes(graph)
        .fold(problems => fail(problems.toString), identity)
      val wiring = BackupWiring.live(configured, database, None, TestComposition.clock)
      val after = before
        .withUserText("""histmersion.backups {
          dir = "changed-backups"
          pg-bin-dir = "changed-tools"
          timeout-seconds = 7
          request-wait-seconds = 0
          keep = 3
          restore-drain-seconds = 2
        }
        histmersion.http.stream-chunk-bytes = 2048""")
        .fold(problem => fail(problem.toString), identity)
      assert(
        graph
          .reload(
            after,
            Set(Plan.Key("histmersion.backups"), Plan.Key("histmersion.http.stream-chunk-bytes")),
            Duration.ZERO
          )
          .isRight
      )
      assertEquals(wiring.settings.current.directory, Root("changed-backups"))
      assertEquals(wiring.settings.current.tools, Root("changed-tools"))
      assertEquals(wiring.settings.current.timeout, Duration.ofSeconds(7))
      assertEquals(wiring.settings.current.waitForRequest, Duration.ZERO)
      assertEquals(wiring.settings.current.keep, Backup.Keep(3))
      assertEquals(wiring.settings.current.drain, Duration.ofSeconds(2))
      assertEquals(wiring.chunks.current, Response.ChunkSize(2048))
      assertEquals(
        wiring.service
          .prepare(Backup.Time.now(TestComposition.clock), Backup.Keep(1))(using Granted.SettingsWrite(Principal.Local))
          .left
          .toOption
          .map(_.head),
        Some(LiveArchives.Refused.ToolMissing)
      )
    }

  test("the composed REST, MCP and CLI catalogue executes a backup and streams its exact binary bytes"):
    val wiring = TestComposition.backups
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      TestComposition.owner,
      backupWiring = Some(wiring)
    ).composition
    assertEquals(composition.listing.commands.count(_.words.headOption.exists(_.shown == "backup")), 2)
    assert(composition.tools.exists(_.name.shown == "backup"))
    assert(!composition.tools.exists(_.name.shown == "backup_download"))
    Scope.supervisedWith(composition) {
      val _ = Scope.fork(composition.backups.jobs.run())
      val endpoints = composition.registry.rest(
        BackupOperations,
        composition.backupHandlers,
        Response.Transport.within(summon[Scope])
      )
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer()
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(endpoints.toList)
          .start()
      )
      val backend = DefaultSyncBackend()
      try
        val created = basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/backup").send(backend)
        assertEquals(created.code.code, 200)
        val current = readFromString[WireBackup.Status](created.body.merge)
        val done =
          composition.backups.jobs.start(Backup.Time.now(TestComposition.clock), Backup.Keep(2), Duration.ofSeconds(5))(
            using Granted.SettingsWrite(Principal.Local)
          )
        assert(done.isRight)
        val status = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/backup/status").send(backend)
        assertEquals(readFromString[WireBackup.Status](status.body.merge).state, WireBackup.State.Done)
        val file = current.file.shown
        val archive = basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/backups/$file")
          .response(asByteArrayAlways)
          .send(backend)
        assertEquals(archive.code.code, 200)
        assertEquals(archive.body.toVector, Content.utf8("PGDMP test archive").toBytes.toVector)
        assertEquals(archive.header("Content-Disposition"), Some(s"attachment; filename=\"$file\""))
      finally
        backend.close()
        binding.stop()
    }
