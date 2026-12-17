package com.histmersion
package server

import api.data.backup.Backup as WireBackup
import api.data.maintenance.Maintenance as WireMaintenance
import config.settings.Layers
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Body, Put, Source}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.data.backup.Backup
import util.data.maintenance.{Maintenance, MaintenanceControllers, VacuumJobs}
import util.database.{Database, Instance, TestDatabase, Writes}
import util.http.Http
import util.identity.{OriginService, PostgresOriginRepository}
import util.jobs.JobsControllers
import util.runtime.Graph
import util.storage.{Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, UriContext}

import java.util.Random

final class RestoreReplaySuite extends FunSuite:
  private def suite: String = "DataOracleSuite"
  private def sourceSuite: String = "m8_restore_replay_source"
  private def targetSuite: String = "m8_restore_replay_target"

  test("compact source inputs and their next-owned writes survive a real restore with every row and sequence"):
    val scenario = DataReplay.scenario(suite)
    val base = DataReplay.document(DataOracle.text(scenario, "base"))
    val requests = DataReplay.requests(suite)
    val rows = DataOracle.field(DataOracle.field(base, requests.head.database), "rows")
    val tables = Vector("sources", "source_aliases", "findings", "source_chunks", "edges", "unresolved_edges")
    val statements =
      tables.flatMap(table => DataOracle.array(rows, table).map(_.asString.getOrElse(fail("no fixture row"))))
    val create = requests
      .flatMap(_.setup)
      .flatMap(DataOracle.array(_, "operations"))
      .find(operation => DataOracle.text(operation, "operation") == "source-create")
      .getOrElse(fail("no captured source-create input"))
    TestDatabase.scratchQuery(sourceSuite) { sourceSettings =>
      TestDatabase.scratchQuery(targetSuite) { targetSettings =>
        TestDatabase.opened(sourceSettings, Instance.Holder("m8-restore-replay-source")) { source =>
          TestDatabase.opened(targetSettings, Instance.Holder("m8-restore-replay-target")) { target =>
            val version = source.migrate().fold(problems => fail(problems.toString), identity)
            assert(target.migrate().isRight)
            TestDatabase.scripted(suite = sourceSuite, script = statements.mkString("\n"))
            LibraryOracleServer.served(source) { (client, port) =>
              val citekey = DataOracle.text(create, "citekey")
              val input = Json.fromJsonObject(
                JsonObject(
                  Vector(
                    "title" -> DataOracle.field(create, "title"),
                    "year" -> DataOracle.field(create, "year"),
                    "authors" -> Json.fromValues(Vector(Json.fromString("Doe, Jane"))),
                    "topics" -> Json.fromValues(Vector(Json.fromString("bronze age"))),
                    "regions" -> Json.fromValues(Vector(Json.fromString("Anatolia"))),
                    "tags" -> Json.fromValues(Vector(Json.fromString("zz-oracle"))),
                    "status" -> Json.fromString("current"),
                    "findings" -> Json.fromValues(
                      DataOracle
                        .array(create, "claims")
                        .map(claim => Json.fromJsonObject(JsonObject(Vector("claim" -> claim))))
                    )
                  )
                )
              )
              val written = basicRequest
                .put(uri"http://127.0.0.1:$port/api/sources/$citekey")
                .contentType("application/json")
                .body(writeToString(input))
                .send(client)
              assertEquals(written.code.code, 200, written.body.merge)
            }
            val excluded = Set("log_events", "log_writes", "log_counts")
            val before = TestDatabase.contents(sourceSettings, excluded)
            assertEquals(before("sources").size, 4)
            Files
              .temporary(Location.Backups) {
                val files = summon[Files]
                given Http = TestComposition.offline
                val layers = Layers
                  .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
                  .flatMap(
                    _.withUserText(
                      s"histmersion.backups.dir = ${writeToString(files.path(Key.Root).shown)}\nhistmersion.backups.pg-bin-dir = \"\""
                    )
                  )
                  .fold(problems => fail(problems.toString), identity)
                val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
                val backupNodes = BackupWiring.nodes(graph).fold(problems => fail(problems.toString), identity)
                val maintenanceNodes =
                  MaintenanceWiring.nodes(graph).fold(problems => fail(problems.toString), identity)
                val backups =
                  BackupWiring.live(backupNodes, sourceSettings, PostgresFixture.searchPath, TestComposition.clock)
                given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
                val archive = backups.service
                  .create(Backup.Time.now(TestComposition.clock), Backup.Keep(2))
                  .fold(problems => fail(problems.toString), identity)
                target.queryAccess { reader =>
                  target
                    .holding {
                      val maintenance = MaintenanceWiring.live(
                        maintenanceNodes,
                        backups,
                        target,
                        targetSettings,
                        reader,
                        summon[Database.Held],
                        PostgresFixture.searchPath,
                        TestComposition.clock
                      )
                      val boot = OriginService(target.transactor, PostgresOriginRepository())
                        .here()
                        .fold(problems => fail(problems.toString), identity)
                      val sources = LibraryOracleServer.stored(target, boot.id, Random(29))
                      val service = maintenance.service(
                        new Maintenance.Owners:
                          def guarded(using ReadTx): Either[Problems, Maintenance.Rows] = sources.guarded
                          def reindex(slice: Maintenance.Slice, creator: Creator)(using
                              Granted.SettingsWrite
                          ): Either[Problems, Maintenance.Reindexed] =
                            sources.reindexed(slice, maintenance.budget.current, creator)
                        ,
                        new Maintenance.Recovery:
                          def invalidate()(using quiet: Writes.Quiet): Vector[Problems] = Vector.empty
                          def reconcile(transactor: Transactor, creator: Creator)(using
                              granted: Granted.SettingsWrite,
                              quiet: Writes.Quiet
                          ): Vector[Problems] =
                            val _ = creator
                            OriginService(transactor, PostgresOriginRepository())
                              .here()
                              .flatMap(here => sources.restored(here.id))
                              .left
                              .toOption
                              .toVector
                      )
                      val memory =
                        TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
                      val answers = ServerAnswers()
                      val controllers = MaintenanceControllers(
                        service,
                        VacuumJobs(service, memory.jobs, maintenance.admission, answers),
                        backups.settings,
                        maintenance.settings,
                        answers,
                        JobsControllers.info
                      )
                      val result = controllers
                        .restore(
                          WireMaintenance.Restore(WireBackup.File.lift.carried(archive.file), None),
                          Creator.Unattributed(Creator.Surface.Rest)
                        )
                        .fold(problems => fail(problems.toString), identity)
                      assertEquals(result.schemaVersion, WireMaintenance.Version.lift.carried(version))
                      assertEquals(TestDatabase.contents(targetSettings, excluded), before)
                      val json = DataOracle.json(writeToString(result)).asObject.getOrElse(fail("no restore result"))
                      val normalized = Json.fromJsonObject(JsonObject(json.fields.map { (name, value) =>
                        name -> (name match
                          case "file"       => Json.fromString("histmersion-STAMP.dump")
                          case "durationMs" => Json.fromString("N")
                          case _            => value)
                      }))
                      val actual = "# restored\n" + OracleAnswer.laidOut(OracleAnswer.sorted(normalized)) +
                        "\n# every row of the restored database is work's: true\n"
                      val original = DataOracle.resource("data/backup.txt")
                      val expected = original
                        .substring(original.indexOf("# restored\n"))
                        .replace("\"schemaVersion\" : \"116\"", s"\"schemaVersion\" : ${writeToString(version.shown)}")
                      assertEquals(actual, expected)
                      val restored = OriginService(target.transactor, PostgresOriginRepository())
                        .here()
                        .fold(problems => fail(problems.toString), identity)
                      assert(restored.id != boot.id)
                      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
                      val fresh = Citekey("zq_after_restore")
                      assertEquals(
                        sources
                          .put(
                            fresh,
                            Put(
                              title = Source.Title("Usable after restore"),
                              authors = Vector.empty,
                              doi = None,
                              year = None,
                              venue = None,
                              status = None,
                              topics = Vector.empty,
                              regions = Vector.empty,
                              tags = Vector.empty,
                              period = None,
                              summary = None,
                              body = Some(Body.Text("usable after restore")),
                              notes = None,
                              citedBy = None,
                              influential = None,
                              provenance = None,
                              calibre = None,
                              findings = Vector.empty,
                              edges = Vector.empty
                            ),
                            Creator.Manual(Creator.Part.Known(Creator.Surface.Web))
                          )
                          .map(_.origin),
                        Right(restored.id)
                      )
                    }
                    .fold(problems => fail(problems.toString), identity)
                }
              }
              .fold(problems => fail(problems.toString), identity)
          }
        }
      }
    }
