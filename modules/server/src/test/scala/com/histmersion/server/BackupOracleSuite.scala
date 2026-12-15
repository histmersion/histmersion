package com.histmersion
package server

import api.data.backup.Backup as WireBackup
import config.settings.Layers
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.data.backup.{Backup, BackupControllers}
import util.database.{Instance, TestDatabase}
import util.http.Http
import util.runtime.{Graph, Scope}
import util.storage.{Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class BackupOracleSuite extends FunSuite:
  private def normalized(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (key, entry) =>
        key -> (key match
          case "bytes" | "durationMs" => Json.fromString("N")
          case "sha256"               => Json.fromString("DIGEST")
          case "createdAt"            => Json.fromString("TS")
          case _                      => normalized(entry))
      }))
    case Json.Arr(entries) => Json.Arr(entries.map(normalized))
    case Json.Str(text) if text.startsWith("histmersion-") && text.endsWith(".dump") =>
      Json.fromString("histmersion-STAMP.dump")
    case other => other

  test("three real backups and retention reproduce master's complete backup section"):
    TestDatabase.scratch("m8_backup_oracle") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-backup-oracle")) { database =>
        assert(database.migrate().isRight)
        Files
          .temporary(Location.Backups) {
            val files = summon[Files]
            val clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
            val before = Layers
              .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
              .fold(problem => fail(problem.toString), identity)
            val directory = writeToString(files.path(Key.Root).shown)
            val configured = before
              .withUserText(s"""histmersion.backups {
            dir = $directory
            pg-bin-dir = "../../runtime/postgres/.pixi/envs/default/bin"
            keep = 2
            request-wait-seconds = 30
          }""")
              .fold(problem => fail(problem.toString), identity)
            given Http = TestComposition.offline
            val graph = Graph[Layers, Http^{}](configured, clock)
            val nodes = BackupWiring
              .nodes(graph)
              .fold(problems => fail(problems.toString), identity)
            val answers = Scope.supervisedWith(files) {
              val wiring = BackupWiring.live(nodes, settings, None, clock)
              val controllers = BackupControllers(wiring.service, wiring.jobs, wiring.settings, clock, ServerAnswers())
              given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
              given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
              val _ = Scope.fork(wiring.jobs.run())
              val created = Vector.fill(3)(controllers.create().fold(problems => fail(problems.toString), identity))
              assert(created.forall(_.state == WireBackup.State.Done))
              assertEquals(created.last.pruned, Vector(created.head.file))
              val listed = controllers.list().fold(problems => fail(problems.toString), identity)
              assertEquals(listed.map(_.file), created.tail.reverse.map(_.file))
              listed.foreach { info =>
                val key = Key.lift.parsed(info.file).fold(refusal => fail(refusal.toString), identity)
                assertEquals(files.readRange(key, Files.Offset(0L), Files.Count(5L)).map(_.text), Right("PGDMP"))
                val digest = files.sha256(key, Files.Count(65536L)).fold(problems => fail(problems.toString), identity)
                val result = created.find(_.file == info.file).getOrElse(fail("missing creation result"))
                assertEquals(result.sha256.map(_.shown), Some(digest.shown))
                val source = wiring.service
                  .download(Backup.File.lift.parsed(info.file).fold(refusal => fail(refusal.toString), identity))
                  .fold(problems => fail(problems.toString), identity)
                var bytes = Vector.empty[Byte]
                var next = source.next().fold(problems => fail(problems.toString), identity)
                while next.isDefined do
                  bytes = bytes ++ next.toVector.flatten
                  next = source.next().fold(problems => fail(problems.toString), identity)
                assertEquals(DataOracle.digest(bytes.toArray), digest.shown)
              }
              created.map(value => DataOracle.json(writeToString(value))) :+
                Json.Arr(listed.map(value => DataOracle.json(writeToString(value))))
            }
            val actual = "# backups\n" + answers
              .map(value => OracleAnswer.laidOut(OracleAnswer.sorted(normalized(value))))
              .mkString("", "\n", "\n")
            val expected = DataOracle.resource("data/backup.txt").split("# restored").head
            assertEquals(actual, expected)
          }
          .fold(problems => fail(problems.toString), identity)
      }
    }
