package com.histmersion
package server

import api.data.exchange.{Merge, MergeOperations}
import config.catalogue.PlacesConfig
import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.Body
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository}
import kernel.boundary.text.Show.shown
import util.data.backup.{Backup, Restore}
import util.data.exchange.{Bundle, Carried, Entry, MergePlanner, MergePlans, Report, Resolution}
import util.data.maintenance.Permit
import util.data.registry.OwnedTable
import util.database.{Database, Instance, Schema, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.runtime.{Live, Response, Scope}
import util.settings.Access
import util.storage.{Files, Key, Location, Root}

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Duration, LocalDate}
import java.util.{Base64, Locale, Random}
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec
import scala.concurrent.duration.FiniteDuration

final class MasterArchiveImportSuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(5, "min")

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def fixture[A](database: Database, schema: Schema.Version)(use: BundleWiring^ => A): A =
    val config = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(error => fail(error.toString), identity)
      .resolved
    val settings = BundlesConfig.read(config).fold(error => fail(error.toString), identity)
    val merge = MergeConfig.read(config).fold(error => fail(error.toString), identity)
    val places = PlacesConfig.settings(config).fold(error => fail(error.toString), identity)
    val origins = OriginService(database.transactor, PostgresOriginRepository())
    val here = accepted(origins.here())
    val sources = LibraryOracleServer.stored(database, origin = here.id)
    val articles = ArticleService(database.transactor, PostgresArticleRepository())
    val assessments = AssessmentService(database.transactor, PostgresAssessmentRepository(), TestComposition.clock)
    val originals = Files.inMemory(Location.IngestOriginals)
    val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(79)), here.id)
    accepted(Files.temporary(Location.Bundles) {
      use(
        BundleWiring.live(
          Live.fixed(settings.modify(_.directory).setTo(summon[Files].path(Key.Root))),
          Live.fixed(merge),
          DataComposition.dataRegistry,
          Vector(
            BundleWiring.automation(database.transactor, database.transactor, sources, articles, site),
            BundleWiring.catalogue(
              database.transactor,
              database.transactor,
              sources,
              settings.page,
              GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm)
            ),
            BundleWiring.library(database.transactor, assessments, originals, settings, Body.Length(4096)),
            BundleWiring.research(database.transactor, database.transactor, settings.chunk),
            BundleWiring.media(database.transactor, database.transactor, sources, articles, settings),
            BundleWiring.personal(database.transactor, database.transactor),
            BundleWiring.identity(database.transactor)
          ),
          origins,
          database.transactor,
          database.transactor,
          schema,
          Permit(),
          TestComposition.clock,
          sources,
          assessments,
          originals,
          Body.Length(4096),
          Bytes.Limit(1048576),
          GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm),
          site
        )
      )
    })

  private def importing[A](wiring: BundleWiring^)(
      use: (Merge.Imported.Request => Either[Problems, Merge.Imported]) => A
  ): A =
    val handlers = TestComposition(
      LibraryOracleServer.bundled,
      Vector.empty,
      TestComposition.owner,
      bundleWiring = Some(wiring)
    ).composition.mergeHandlers
    use(request => handlers.answer(MergeOperations.Import, request, Principal.Local))

  private def captured: Vector[Byte] =
    val hash = "24a7d6af6a47577b9baa9cb2991b02b857d2e5d3187f4a656f0ffe39ad9589f7"
    val stream = getClass.getClassLoader.getResourceAsStream(s"oracle/m8/capture/$hash.bin")
    val bytes = try stream.readAllBytes().toVector
    finally stream.close()
    assertEquals(DataOracle.digest(bytes), hash)
    bytes

  private def landed(
      files: Map[String, String],
      imported: Map[String, Vector[String]],
      fresh: Boolean
  ): Vector[(String, Int)] =
    val removed = files
      .get("entities/tombstones.ndjson")
      .toVector
      .flatMap(_.linesIterator.filter(_.nonEmpty).map(DataOracle.json).map(DataOracle.text(_, "uid")))
      .toSet
    DataComposition.dataRegistry.carried.map(_._2).flatMap { entry =>
      entry.table.map(_.shown).zip(files.get(entry.name.toString)).map { (table, text) =>
        val lines = text.linesIterator.filter(_.nonEmpty).map(DataOracle.json).toVector
        val rows = imported.getOrElse(table, fail(s"no table $table")).map(DataOracle.json)
        if fresh then
          assert(rows.size >= lines.size, s"$table holds ${rows.size.toString} of ${lines.size.toString} lines")
        lines
          .filter(_.asObject.exists(_("uid").nonEmpty))
          .filterNot(line => table != "tombstones" && removed(DataOracle.text(line, "uid")))
          .foreach { line =>
            val uid = DataOracle.text(line, "uid")
            val row = rows
              .find(_.asObject.flatMap(_("uid")).flatMap(_.asString).contains(uid))
              .getOrElse(fail(s"$table lost $uid"))
            MasterArchiveImportSuite.identifying.foreach { name =>
              val carried = line.asObject.flatMap(_(name)).flatMap(_.asString)
              val stored = row.asObject.flatMap(_(name)).flatMap(_.asString)
              if fresh && carried.nonEmpty && stored.nonEmpty then assertEquals(stored, carried, s"$table $uid $name")
            }
          }
        table -> lines.size
      }
    }

  MasterArchiveImportSuite.owners.foreach { (suite, imports) =>
    test(
      s"master's ${suite.stripSuffix("OracleSuite").toLowerCase(Locale.ROOT)} archives import whole and since without losing a row"
    ):
      val requests = DataReplay.requests(suite)
      imports.map(requests(_).database).distinct.zipWithIndex.foreach { (name, number) =>
        TestDatabase.scratch(s"master_archive_${suite.toLowerCase(Locale.ROOT)}_${number.toString}") { settings =>
          TestDatabase.opened(settings, Instance.Holder("master-archive-import")) { database =>
            val schema = accepted(database.migrate())
            fixture(database, schema) { wiring =>
              importing(wiring) { importer =>
                imports.filter(index => requests(index).database == name).zipWithIndex.foreach { (index, order) =>
                  val bytes =
                    DataReplay.expected(requests(requests(index).bodyFrom.getOrElse(fail("no captured archive")))).body
                  val archive = Base64.getEncoder.encodeToString(bytes.toArray)
                  val request = readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")
                  val result = accepted(importer(request))
                  assertEquals(result.applied.shown, "true", writeToString(result))
                  val imported = TestDatabase.contents(settings, Set.empty)
                  val _ = landed(MasterArchiveImportSuite.entries(bytes), imported, fresh = order == 0)
                  val repeated = accepted(importer(request))
                  assertEquals(repeated.applied.shown, "true", writeToString(repeated))
                  assertEquals(
                    MasterArchiveImportSuite.entities(TestDatabase.contents(settings, Set.empty)),
                    MasterArchiveImportSuite.entities(imported),
                    s"$suite ${index.toString} repeated"
                  )
                }
              }
            }
          }
        }
      }
  }

  test("master's frozen mixed archive imports every row it carries; a dry run and a repeat change nothing"):
    val archive = Base64.getEncoder.encodeToString(captured.toArray)
    TestDatabase.scratch("m8_import_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("bundle-import-replay")) { database =>
        val schema = accepted(database.migrate())
        fixture(database, schema) { wiring =>
          importing(wiring) { importer =>
            val before = TestDatabase.contents(settings, Set.empty)
            val preview = accepted(
              importer(readFromString[Merge.Imported.Request](s"""{"archive":"$archive","dryRun":true}"""))
            )
            assertEquals(preview.applied.shown, "false", writeToString(preview))
            assertEquals(TestDatabase.contents(settings, Set.empty), before)
            val result = accepted(importer(readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")))
            assertEquals(result.applied.shown, "true", writeToString(result))
            assertEquals(result.blobs.shown, "7")
            val imported = TestDatabase.contents(settings, Set.empty)
            val kept = landed(MasterArchiveImportSuite.entries(captured), imported, fresh = true)
            assertEquals(
              kept.toMap,
              Map(
                "goals" -> 1,
                "queue_items" -> 4,
                "places" -> 1,
                "periods" -> 1,
                "events" -> 1,
                "attestations" -> 1,
                "assets" -> 2,
                "asset_links" -> 0,
                "sources" -> 4,
                "findings" -> 5,
                "articles" -> 2,
                "article_versions" -> 4
              )
            )
            val repeated = accepted(importer(readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")))
            assertEquals(repeated.applied.shown, "true", writeToString(repeated))
            assertEquals(TestDatabase.contents(settings, Set.empty), imported)
          }
        }
      }
    }

  test("a whole bundle next writes carries every owner row of an instance into an empty one"):
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val archive = Base64.getEncoder.encodeToString(captured.toArray)
    val whole = readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")
    val (written, source) = TestDatabase.scratch("bundle_round_from") { settings =>
      TestDatabase.opened(settings, Instance.Holder("round-from")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          assertEquals(importing(wiring)(importer => accepted(importer(whole))).applied.shown, "true")
          accepted(database.transactor.write(Right(MasterArchiveImportSuite.annotated())))
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Bundle.Part): Either[Problems, Unit] =
              bytes ++= Bundle.Part.vector(part)
              Right(())
          val _ = accepted(wiring.service.write(Bundle.Scope(None), output))
          bytes.result() -> TestDatabase.contents(settings, Set.empty)
        }
      }
    }
    val target = TestDatabase.scratch("bundle_round_to") { settings =>
      TestDatabase.opened(settings, Instance.Holder("round-to")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          accepted(database.transactor.write(Right(MasterArchiveImportSuite.gazetteer())))
          val encoded = Base64.getEncoder.encodeToString(written.toArray)
          val result = importing(wiring)(importer =>
            accepted(importer(readFromString[Merge.Imported.Request](s"""{"archive":"$encoded"}""")))
          )
          assertEquals(result.applied.shown, "true", writeToString(result))
          val again = accepted(
            wiring.planning.service
              .planFile(Input(written), MergePlans.Resolutions(Vector.empty, None), wiring.planning.settings.current)
          )
          assertEquals(again.changes, MergePlanner.Changes(0))
          TestDatabase.contents(settings, Set.empty)
        }
      }
    }
    val carried = DataComposition.dataRegistry.contributions.flatMap(_.tables).collect {
      case OwnedTable(name, OwnedTable.Transfer.Carried(_)) => name.shown
    }
    assertEquals(
      MasterArchiveImportSuite.annotatedTables.filter(table => source.getOrElse(table, Vector.empty).isEmpty),
      Vector.empty
    )
    carried.foreach { table =>
      assertEquals(
        MasterArchiveImportSuite.owned(target.getOrElse(table, Vector.empty)),
        MasterArchiveImportSuite.owned(source.getOrElse(table, Vector.empty)),
        table
      )
    }

  test("a since bundle whose event candidates name an event the receiver already holds imports"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val archive = Base64.getEncoder.encodeToString(captured.toArray)
    val whole = readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")
    val since = TestDatabase.scratch("m8_candidates_from") { settings =>
      TestDatabase.opened(settings, Instance.Holder("candidates-from")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          assertEquals(importing(wiring)(importer => accepted(importer(whole))).applied.shown, "true")
          val _ = database.transactor.write(
            Right(
              sql"""INSERT INTO event_link_candidates (event_id, citekey, score, status, computed_at, creator)
                    VALUES ('zz_event', 'zzalpha2001_storm', 0.9, 'confirmed', '2030-01-01T00:00:00Z',
                            '{"kind":"manual","surface":"internal"}')""".update.written
            )
          )
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Bundle.Part): Either[Problems, Unit] =
              bytes ++= Bundle.Part.vector(part)
              Right(())
          val manifest = accepted(
            wiring.service.write(Bundle.Scope(Some(Bundle.Time.startOf(LocalDate.of(2029, 1, 1)))), output)
          )
          val lines = manifest.files.map(file => file.path -> file.lines.shown).toMap
          assertEquals(lines.get(Entry.Name("entities/event-candidates.ndjson")), Some("1"))
          assertEquals(lines.get(Entry.Name("entities/events.ndjson")), Some("0"))
          bytes.result()
        }
      }
    }
    TestDatabase.scratch("m8_candidates_to") { settings =>
      TestDatabase.opened(settings, Instance.Holder("candidates-to")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          val result = importing(wiring) { importer =>
            assertEquals(accepted(importer(whole)).applied.shown, "true")
            val encoded = Base64.getEncoder.encodeToString(since.toArray)
            accepted(importer(readFromString[Merge.Imported.Request](s"""{"archive":"$encoded"}""")))
          }
          assertEquals(result.applied.shown, "true", writeToString(result))
          val stored = database.transactor.read(
            sql"SELECT status FROM event_link_candidates WHERE event_id = 'zz_event'".query[String].rows
          )
          assertEquals(stored, Right(Vector("confirmed")))
        }
      }
    }

  test("an imported place override re-places the findings already here at that place, and only those"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val archive = Base64.getEncoder.encodeToString(captured.toArray)
    val whole = readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}""")
    val since = TestDatabase.scratch("override_placed_from") { settings =>
      TestDatabase.opened(settings, Instance.Holder("override-placed-from")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          assertEquals(importing(wiring)(importer => accepted(importer(whole))).applied.shown, "true")
          accepted(database.transactor.write(Right(MasterArchiveImportSuite.redated())))
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Bundle.Part): Either[Problems, Unit] =
              bytes ++= Bundle.Part.vector(part)
              Right(())
          val manifest = accepted(
            wiring.service.write(Bundle.Scope(Some(Bundle.Time.startOf(LocalDate.of(2030, 1, 8)))), output)
          )
          val lines = manifest.files.map(file => file.path -> file.lines.shown).toMap
          assertEquals(lines.get(Entry.Name("entities/place-overrides.ndjson")), Some("1"))
          assert(lines.get(Entry.Name("entities/findings.ndjson")).forall(_ == "0"), lines.toString)
          bytes.result()
        }
      }
    }
    TestDatabase.scratch("override_placed_to") { settings =>
      TestDatabase.opened(settings, Instance.Holder("override-placed-to")) { database =>
        fixture(database, accepted(database.migrate())) { wiring =>
          def placements(): Vector[String] = accepted(
            database.transactor.read(
              sql"""SELECT finding_id || ' ' || place_id FROM finding_places
                    ORDER BY finding_id COLLATE "C", place_id COLLATE "C"""".query[String].rows
            )
          )
          assertEquals(importing(wiring)(importer => accepted(importer(whole))).applied.shown, "true")
          accepted(database.transactor.write(Right(MasterArchiveImportSuite.gazetteer())))
          accepted(database.transactor.write(Right(MasterArchiveImportSuite.found())))
          val before = placements()
          assert(!before.exists(_.endsWith(" zz_gazetteer")), before.toString)
          val encoded = Base64.getEncoder.encodeToString(since.toArray)
          val result = importing(wiring)(importer =>
            accepted(importer(readFromString[Merge.Imported.Request](s"""{"archive":"$encoded"}""")))
          )
          assertEquals(result.applied.shown, "true", writeToString(result))
          val after = placements()
          assertEquals(
            after.filter(_.endsWith(" zz_gazetteer")).map(_.takeWhile(_ != ' ').takeRight(5)),
            Vector("#zz91")
          )
          assertEquals(after.filterNot(_.endsWith(" zz_gazetteer")), before)
        }
      }
    }

  test("database apply backs up the preimage, commits every owner and replays without another backup"):
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    TestDatabase.scratch("m8_apply_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("merge-apply-replay")) { database =>
        val schema = accepted(database.migrate())
        accepted(Files.temporary(Location.Backups) {
          val directory = summon[Files].path(Key("archives"))
          val backups = BackupWiring.live(
            BackupWiring.Settings(
              Live.fixed(
                Backup.Settings(
                  directory = directory,
                  tools = Root(""),
                  timeout = Duration.ofSeconds(30),
                  waitForRequest = Duration.ZERO,
                  keep = Backup.Keep(2),
                  drain = Duration.ofSeconds(1),
                  restore = Restore.Settings(timeout = Duration.ofSeconds(600), jobs = Restore.Jobs(2))
                )
              ),
              Live.fixed(BackupWiring.Chunks(Files.Count(4096), Response.ChunkSize(4096)))
            ),
            settings,
            PostgresFixture.searchPath,
            TestComposition.clock
          )
          fixture(database, schema) { wiring =>
            val uploaded = accepted(wiring.service.upload(Input(captured)))
            val merge = wiring.planning.settings.current
            val plan = accepted(
              wiring.planning.service.planFile(Input(captured), MergePlans.Resolutions(Vector.empty, None), merge)
            )
            val service = wiring.applying.service(backups.beforeMerge)
            val creator = Creator.Manual(Creator.Part.Unrecorded)
            val before = TestDatabase.contents(settings, Set.empty)
            assertEquals(backups.service.list(), Right(Vector.empty))
            val report = accepted(
              service.applyFile(Input(captured), uploaded.sha256, plan.hash, Resolution.empty, merge, creator)
            )
            assertEquals(report.applied, Report.Status.Applied)
            assert(report.mergeId.nonEmpty)
            assert(TestDatabase.contents(settings, Set.empty) != before)
            val saved = accepted(backups.service.list())
            assertEquals(saved.size, 1)
            val after = TestDatabase.contents(settings, Set.empty)
            val again = accepted(
              wiring.planning.service.planFile(Input(captured), MergePlans.Resolutions(Vector.empty, None), merge)
            )
            assertEquals(again.changes, MergePlanner.Changes(0))
            val repeated = accepted(
              service.applyFile(Input(captured), uploaded.sha256, again.hash, Resolution.empty, merge, creator)
            )
            assertEquals(repeated.mergeId, None)
            assertEquals(backups.service.list(), Right(saved))
            assertEquals(TestDatabase.contents(settings, Set.empty), after)
            publicApply(wiring, backups, uploaded.sha256, again.hash)
            assertEquals(backups.service.list(), Right(saved))
            assertEquals(TestDatabase.contents(settings, Set.empty), after)
          }
        })
      }
    }

  private def publicApply(
      wiring: BundleWiring^,
      backups: BackupWiring^,
      digest: Bundle.Digest,
      expected: MergePlanner.Hash
  ): Unit =
    val asked = readFromString[Merge.Apply.Request](s"""{"bundle":"${digest.shown}","planHash":"${expected.shown}"}""")
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      TestComposition.owner,
      backupWiring = Some(backups),
      bundleWiring = Some(wiring)
    ).composition
    val served = composition.served.toList
    val options = composition.options
    val applyJobs = composition.mergeApplyJobs
    Scope.supervisedWith(applyJobs) {
      val _ = Scope.fork(applyJobs.run())
      val binding =
        summon[Scope].lending(NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      def sent(method: String, path: String, body: String): (Int, String) =
        val answer = basicRequest
          .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
          .contentType("application/json")
          .header("Accept", "application/json, text/event-stream")
          .body(body)
          .send(backend)
        answer.code.code -> answer.body.merge
      try
        assertEquals(sent(method = "GET", path = "/api/merges", body = ""), 200 -> "[]")
        val started = sent(method = "POST", path = "/api/merge/apply", body = writeToString(asked))
        assertEquals(started._1, 200, started._2)
        val job = readFromString[Merge.Apply](started._2)
        assertEquals(job.state, Merge.Apply.State.Done)
        assertEquals(job.result.flatMap(_.mergeId), None)
        assertEquals(sent(method = "GET", path = s"/api/merge/apply/${job.job.shown}", body = ""), started)
        val stale = sent(
          method = "POST",
          path = "/api/merge/apply",
          body = s"""{"bundle":"${digest.shown}","planHash":"stale"}"""
        )
        assertEquals(stale._1, 200, stale._2)
        val refused = readFromString[Merge.Apply](stale._2)
        assertEquals(refused.state, Merge.Apply.State.Failed)
        assertEquals(refused.problems.map(_.head.`case`.shown), Some("PlanChanged"))
        val mcp = sent(
          method = "POST",
          path = "/mcp",
          body =
            s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"merge_apply","arguments":{"body":${writeToString(
                asked
              )}}}}"""
        )
        assertEquals(mcp._1, 200, mcp._2)
        assert(!mcp._2.contains("\"isError\":true"), mcp._2)
        assert(mcp._2.contains("done"), mcp._2)
      finally backend.close()
    }
    val reader = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.reader).composition
    assert(reader.mergeHandlers.answer(MergeOperations.Apply, asked, Principal.Local).isLeft)

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending = AtomicReference(bytes)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val before = pending.getAndSet(Vector.empty)
      Right(Option.when(before.nonEmpty)(Bundle.Part.from(before)))

object MasterArchiveImportSuite:
  def identifying: Vector[String] = Vector("citekey", "slug", "id", "name", "label", "title", "text", "kind")

  def annotatedTables: Vector[String] =
    Vector(
      "article_critique_reasons",
      "review_ledgers",
      "media_links",
      "assets",
      "queue_items",
      "assessments",
      "notes",
      "bookmarks",
      "read_marks",
      "place_overrides",
      "place_removals",
      "place_aliases"
    )

  def gazetteer()(using WriteTx): Unit =
    val _ = sql"""INSERT INTO places (id, label, kind, geom, period, uid, origin, dataset, updated_at, creator,
                    created_at)
                  VALUES ('zz_gazetteer', 'Gazetteer place', 'settlement', ST_SetSRID(ST_MakePoint(35.5, 39.25), 4326),
                    int8range(-2000, -1000, '[]'), '01900000-0000-7000-8000-000000000001',
                    '01900000-0000-7000-8000-000000000002', 'seed', '2030-01-01T00:00:00Z',
                    '{"kind": "unknown"}'::jsonb, '2030-01-01T00:00:00Z')""".update.written

  def corrected(creator: String)(using WriteTx): Unit =
    val _ = sql"""INSERT INTO place_overrides (place_id, kind, period, reason, source_kind, source_period,
                    source_start_unknown, creator, created_at, updated_at)
                  SELECT id, 'fortress', int8range(-1500, -1200, '[]'), 'dated by its excavation', kind, period,
                    start_unknown, $creator::jsonb, '2030-01-08T00:00:00Z', '2030-01-09T00:00:00Z'
                  FROM places WHERE id = 'zz_gazetteer'""".update.written
    val _ = sql"""UPDATE places SET kind = kind, period = period WHERE id = 'zz_gazetteer'""".update.written
    val _ = sql"""UPDATE places SET updated_at = '2030-01-01T00:00:00Z' WHERE id = 'zz_gazetteer'""".update.written
    val _ = sql"""INSERT INTO place_aliases (alias, place_id, created_at)
                  VALUES ('zz_old_gazetteer', 'zz_gazetteer', '2030-01-09T00:00:00Z')""".update.written
    val _ = sql"""INSERT INTO place_removals (id, label, reason, removed_at)
                  VALUES ('zz_removed', 'A removed place', 'a duplicate', '2030-01-10T00:00:00Z')""".update.written

  def redated()(using WriteTx): Unit =
    gazetteer()
    val _ = sql"""INSERT INTO place_overrides (place_id, period, reason, source_kind, source_period,
                    source_start_unknown, creator, created_at, updated_at)
                  SELECT id, int8range(-900, -800, '[]'), 'a later occupation', kind, period, start_unknown,
                    '{"kind": "manual", "surface": "internal"}'::jsonb, '2030-01-08T12:00:00Z',
                    '2030-01-09T00:00:00Z'
                  FROM places WHERE id = 'zz_gazetteer'""".update.written
    val _ = sql"""UPDATE places SET kind = kind, period = period WHERE id = 'zz_gazetteer'""".update.written
    val _ = sql"""UPDATE places SET updated_at = '2030-01-01T00:00:00Z' WHERE id = 'zz_gazetteer'""".update.written

  def found()(using WriteTx): Unit =
    val _ = sql"""INSERT INTO findings (id, citekey, claim, geom, period, creator, updated_at)
                  SELECT min(citekey) || '#zz91', min(citekey), 'a wall of the later occupation',
                    ST_SetSRID(ST_MakePoint(35.5, 39.25), 4326), int8range(-850, -850, '[]'),
                    '{"kind": "unknown"}'::jsonb, '2030-01-02T00:00:00Z'
                  FROM sources""".update.written

  def personal(creator: String)(using WriteTx): Unit =
    val _ = sql"""INSERT INTO notes (id, user_id, target_kind, target_id, target_label, body, origin, created_at,
                    updated_at, creator)
                  SELECT '01900000-0000-7000-8000-000000000011', 'local', 'source', min(citekey), 'A source',
                    'the walls are later than the gate', histmersion_instance_id(), '2030-01-11T00:00:00Z',
                    '2030-01-12T00:00:00Z', $creator::jsonb FROM sources""".update.written
    val _ = sql"""INSERT INTO notes (id, user_id, target_kind, lat, lon, body, origin, created_at, updated_at,
                    deleted_at, creator)
                  VALUES ('01900000-0000-7000-8000-000000000012', 'local', 'point', 39.25, 35.5, 'a removed note',
                    histmersion_instance_id(), '2030-01-11T00:00:00Z', '2030-01-13T00:00:00Z',
                    '2030-01-13T00:00:00Z', $creator::jsonb)""".update.written
    val _ = sql"""INSERT INTO bookmarks (id, user_id, target_kind, target_id, label, origin, created_at, updated_at,
                    creator)
                  SELECT '01900000-0000-7000-8000-000000000021', 'local', 'source', min(citekey), 'walls',
                    histmersion_instance_id(), '2030-01-11T00:00:00Z', '2030-01-12T00:00:00Z', $creator::jsonb
                  FROM sources""".update.written
    val _ = sql"""INSERT INTO bookmarks (id, user_id, target_kind, lat, lon, zoom, period_start, period_end, view,
                    label, origin, created_at, updated_at, deleted_at, creator)
                  VALUES ('01900000-0000-7000-8000-000000000022', 'local', 'view', 39.25, 35.5, 6, -1500, -1200,
                    'map', 'Anatolia', histmersion_instance_id(), '2030-01-11T00:00:00Z', '2030-01-13T00:00:00Z',
                    '2030-01-13T00:00:00Z', $creator::jsonb)""".update.written
    val _ = sql"""INSERT INTO read_marks (id, user_id, target_kind, target_id, read_at, opened_at, origin,
                    created_at, updated_at)
                  SELECT '01900000-0000-7000-8000-000000000031', 'local', 'source', min(citekey),
                    '2030-01-14T00:00:00Z', '2030-01-14T00:00:00Z', histmersion_instance_id(),
                    '2030-01-14T00:00:00Z', '2030-01-14T00:00:00Z' FROM sources""".update.written

  def annotated()(using WriteTx): Unit =
    val creator = """{"kind": "manual", "surface": "internal"}"""
    gazetteer()
    corrected(creator)
    personal(creator)
    val filter = """{"query": "walls", "topics": [], "tags": [], "status": [], "places": [], "authors": [],
                     "extraQueries": []}"""
    val _ = sql"""UPDATE articles SET coverage_filter = $filter::jsonb,
                    coverage_reasons = '{"zzalpha2001_storm": "names the storm"}'::jsonb
                  WHERE slug = (SELECT min(slug) FROM articles)""".update.written
    val _ = sql"""INSERT INTO article_critique_reasons (slug, src, dst, reason, set_by, set_at)
                  SELECT (SELECT min(slug) FROM articles), min(citekey), max(citekey), 'they disagree on the date',
                         'person', '2030-01-02T00:00:00Z' FROM sources""".update.written
    val _ = sql"""INSERT INTO review_ledgers (slug, ledger, creator, created_at, updated_at)
                  SELECT min(slug), jsonb_build_object('slug', min(slug), 'entries', '[]'::jsonb,
                         'lessons', '[]'::jsonb), $creator::jsonb, '2030-01-03T00:00:00Z', '2030-01-04T00:00:00Z'
                  FROM articles""".update.written
    val _ = sql"""INSERT INTO assets (citekey, name, mime, bytes, sha256, license, source_url, original_url, author,
                    credit, license_url, retrieved_at, creator, updated_at, created_at)
                  SELECT min(citekey), 'zz-figure.png', 'image/png', decode('0304', 'hex'),
                    encode(sha256(decode('0304', 'hex')), 'hex'), 'CC BY 4.0', 'https://example.org/plate',
                    'https://example.org/plate.png', 'B. Author', 'B. Credit',
                    'https://creativecommons.org/licenses/by/4.0/', '2030-01-05T00:00:00Z', $creator::jsonb,
                    '2030-01-05T00:00:00Z', ${TestComposition.clock.instant().toString}::timestamptz
                  FROM sources""".update.written
    val _ = sql"""UPDATE queue_items SET goal_slug = (SELECT min(slug) FROM goals), actor = 'agents'
                  WHERE id = (SELECT min(id) FROM queue_items)""".update.written
    val _ = sql"""INSERT INTO assessments (citekey, checked_at, retracted, notices, cited_by, influential, verdict,
                    creator)
                  SELECT min(citekey), '2030-01-07T00:00:00Z', false,
                         '{"retractionWatch": [], "crossrefUpdates": []}'::jsonb, 3, 1, 'unassessed', $creator::jsonb
                  FROM sources""".update.written
    val _ = sql"""INSERT INTO assets (name, mime, bytes, sha256, provider, provider_key, source_url, original_url,
                    author, credit, license, license_url, retrieved_at, creator, updated_at)
                  VALUES ('zz-picture.jpg', 'image/jpeg', decode('0102', 'hex'), encode(sha256(decode('0102', 'hex')), 'hex'),
                    'wikidata', 'Q1', 'https://example.org/page', 'https://example.org/file.jpg', 'A. Author',
                    'A. Credit', 'CC BY 4.0', 'https://creativecommons.org/licenses/by/4.0/',
                    '2030-01-05T00:00:00Z', $creator::jsonb, '2030-01-05T00:00:00Z')""".update.written
    val _ = sql"""INSERT INTO media_links (asset_uid, target_type, target_id, role, property, item, rank, created_at,
                    basis)
                  SELECT uid, 'place', 'zz_place', 'image', 'P18', 'Q1', 0, '2030-01-06T00:00:00Z', 'wikidata'
                  FROM assets WHERE provider_key = 'Q1'""".update.written

  def owned(rows: Vector[String]): Vector[String] =
    rows.map(DataOracle.json).map(writeToString(_)(using JsonCodec.jsonValueCodec)).sorted

  def owners: Vector[(String, Vector[Int])] = Vector(
    "CatalogueOracleSuite" -> Vector(448, 535, 573),
    "LibraryOracleSuite" -> Vector(6, 21, 7, 22),
    "ResearchOracleSuite" -> Vector(9, 21, 10, 22),
    "MediaOracleSuite" -> Vector(36, 53)
  )

  def entities(rows: Map[String, Vector[String]]): Map[String, Vector[String]] =
    rows.filterNot((table, _) =>
      Set(
        "merges",
        "map_changes",
        "log_writes",
        "log_events",
        "jobs",
        "job_events",
        "instance",
        "flyway_schema_history"
      )(
        table
      ) || table.startsWith("sequence:") || table.startsWith("merge")
    )

  def entries(archive: Vector[Byte]): Map[String, String] =
    val input = GZIPInputStream(ByteArrayInputStream(archive.toArray))
    @tailrec def read(found: Map[String, String]): Map[String, String] =
      val header = input.readNBytes(512)
      if header.length < 512 || header.forall(_ == 0.toByte) then found
      else
        val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
        val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
        val bytes = input.readNBytes(size)
        val _ = input.readNBytes((512 - size % 512) % 512)
        read(found.updated(name, String(bytes, UTF_8)))
    try read(Map.empty)
    finally input.close()
