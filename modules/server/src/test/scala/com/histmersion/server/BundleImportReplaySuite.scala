package com.histmersion
package server

import api.data.exchange.{Merge, MergeOperations}
import config.catalogue.PlacesConfig
import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.Body
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository}
import kernel.boundary.text.Show.shown
import util.data.exchange.Carried
import util.data.maintenance.Permit
import util.database.{Database, Instance, Schema, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.runtime.Live
import util.storage.{Files, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.util.{Base64, Random}

final class BundleImportReplaySuite extends FunSuite:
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
    use(
      BundleWiring.live(
        Live.fixed(settings),
        Live.fixed(merge),
        Composition.dataRegistry,
        Vector(
          BundleWiring.automation(database.transactor, database.transactor, sources, articles, site),
          BundleWiring.catalogue(database.transactor, database.transactor, sources, settings.page),
          BundleWiring.library(database.transactor, assessments, originals, settings, Body.Length(4096)),
          BundleWiring.research(database.transactor, database.transactor, settings.chunk),
          BundleWiring.media(database.transactor, database.transactor, sources, articles, settings),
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

  private def imported(wiring: BundleWiring^, request: Merge.Imported.Request): Either[Problems, Merge.Imported] =
    TestComposition(
      LibraryOracleServer.bundled,
      Vector.empty,
      TestComposition.owner,
      bundleWiring = Some(wiring)
    ).composition.mergeHandlers.answer(MergeOperations.Import, request, Principal.Local)

  test("the frozen mixed archive imports through production owner dispatch and dry run leaves every table unchanged"):
    val hash = "24a7d6af6a47577b9baa9cb2991b02b857d2e5d3187f4a656f0ffe39ad9589f7"
    val stream = getClass.getClassLoader.getResourceAsStream(s"oracle/m8/capture/$hash.bin")
    val bytes = try stream.readAllBytes()
    finally stream.close()
    assertEquals(DataOracle.digest(bytes), hash)
    val archive = Base64.getEncoder.encodeToString(bytes)
    TestDatabase.scratch("m8_import_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("bundle-import-replay")) { database =>
        val schema = accepted(database.migrate())
        fixture(database, schema) { wiring =>
          val before = TestDatabase.contents(settings, Set.empty)
          val preview = accepted(
            this.imported(wiring, readFromString[Merge.Imported.Request](s"""{"archive":"$archive","dryRun":true}"""))
          )
          assertEquals(preview.applied.shown, "false", writeToString(preview))
          assertEquals(TestDatabase.contents(settings, Set.empty), before)
          val result = accepted(
            this.imported(wiring, readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}"""))
          )
          assertEquals(result.applied.shown, "true", writeToString(result))
          assertEquals(result.blobs.shown, "7")
          val golden =
            DataOracle.resource("data/import.txt").linesIterator.drop(1).takeWhile(!_.startsWith("# ")).mkString("\n")
          assertEquals(
            OracleAnswer.sorted(DataOracle.field(DataOracle.json(writeToString(result)), "counts")),
            OracleAnswer.sorted(DataOracle.field(DataOracle.json(golden), "counts"))
          )
          val normalized = OracleAnswer(Map(result.from.id.shown -> "instance:work")).of(
            200,
            writeToString(result).replace(result.planHash.getOrElse(fail("missing plan hash")).shown, "DIGEST")
          )
          assertEquals(
            OracleAnswer.sorted(DataOracle.json(OracleAnswer.without(normalized, Set("ok")).drop(4))),
            OracleAnswer.sorted(DataOracle.json(golden))
          )
          val imported = TestDatabase.contents(settings, Set.empty)
          BundleImportRows.check(settings, result, imported)
          val repeated = accepted(
            this.imported(wiring, readFromString[Merge.Imported.Request](s"""{"archive":"$archive"}"""))
          )
          assertEquals(repeated.applied.shown, "true", writeToString(repeated))
          assertEquals(TestDatabase.contents(settings, Set.empty), imported)
        }
      }
    }
