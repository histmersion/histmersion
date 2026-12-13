package com.histmersion
package server

import api.catalogue.periods.PeriodsOperations
import domain.catalogue.periods.{HistoricalPeriod, PeriodService, PeriodsSources, PostgresPeriodRepository}
import kernel.boundary.json.NewtypeJson.given
import util.database.Database
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.settings.Access

import hearth.kindlings.jsoniterjson.Json
import munit.{FailException, FunSuite}
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8

final class DataReplaySuite extends FunSuite:
  private def suite: String = "CatalogueOracleSuite"

  private def seed: PeriodsOperations.DatasetBody =
    val base = DataReplay.document(DataOracle.text(DataReplay.scenario(suite), "base"))
    val first = DataOracle.field(base, DataReplay.requests(suite).head.database)
    val file = DataOracle
      .array(first, "files")
      .find(entry => DataOracle.text(entry, "path") == "init-data/periods/periodo-seed.json")
      .getOrElse(fail("no pinned master seed input"))
    val text = String(DataReplay.verified(DataOracle.field(file, "artifact")), UTF_8)
    summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]].decode(text) match
      case DecodeResult.Value(body) => body
      case _: DecodeResult.Failure  => fail("master's seed input did not decode")

  private def sent(database: Database, request: DataReplay.Request): DataReplay.Answer =
    val sources = PeriodsSources(
      seedDocument = () => Right(seed),
      download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
      collections = Vector.empty
    )
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback"))
    val periods =
      PeriodService(database.transactor, PostgresPeriodRepository(), PeriodService.Site(TestComposition.clock))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner)
      .composition(periods, sources)
    val options = composition.options
    val served = composition.served.toList
    Scope.supervised {
      val binding = summon[Scope].lending(
        NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start()
      )
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest
          .method(Method(request.method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${request.path}"))
          .contentType("text/plain")
          .body(request.input.toArray)
          .send(backend)
        DataReplay.Answer(answer.code.code, answer.body.merge.getBytes(UTF_8).toVector)
      finally backend.close()
    }

  private def prepare(database: Database, base: Json): Unit =
    assert(DataOracle.field(base, "rows").asObject.exists(!_.fields.exists(_._1 == "periods")))
    assert(periodsEmpty(database))

  private def periodsEmpty(database: Database): Boolean =
    val periods =
      PeriodService(database.transactor, PostgresPeriodRepository(), PeriodService.Site(TestComposition.clock))
    periods.presetCount.fold(problems => fail(problems.toString), count => count == PeriodService.Count(0))

  private def compared(request: DataReplay.Request, actual: DataReplay.Answer, expected: DataReplay.Answer): Unit =
    val normal = OracleAnswer(Map.empty)
    assertEquals(
      normal.of(actual.status, String(actual.body.toArray, UTF_8)),
      normal.of(expected.status, String(expected.body.toArray, UTF_8)),
      request.path
    )

  private def noSetup(databases: Map[String, Database], setup: Json): Unit =
    fail(
      s"unexpected direct setup for the catalogue seed/import prefix: ${DataOracle.text(setup, "source")}, ${databases.size} collections"
    )

  test("a requested pre-state is rebuilt by replaying the earlier master requests against next"):
    val first = DataReplay.replay(suite, 1)(prepare)(noSetup)((databases, request) =>
      sent(databases(request.database), request)
    )(compared)
    val second = DataReplay.replay(suite, 1)(prepare)(noSetup)((databases, request) =>
      sent(databases(request.database), request)
    )(compared)
    assertEquals(first, second)
    assertEquals(first.size, 2)

  test("omitting the earlier seed cannot reproduce master's second answer"):
    DataReplay.rebuild(suite, 1)(prepare) { (databases, prefix) =>
      val request = prefix.last
      val actual = sent(databases(request.database), request)
      assertEquals(actual.status, DataReplay.expected(request).status)
      assertNotEquals(actual.body, DataReplay.expected(request).body)
      assertEquals(
        DataOracle.field(DataOracle.json(String(actual.body.toArray, UTF_8)), "presets").asNumber.flatMap(_.toInt),
        Some(0)
      )
    }

  test("unsafe database targets are refused before opening the replay world"):
    DataReplay.checkedTarget("jdbc:postgresql://127.0.0.1:55473/m8_test")
    Vector(
      "jdbc:postgresql://127.0.0.1:5432/live",
      "jdbc:postgresql://127.0.0.1:55573/other_test",
      "jdbc:postgresql://127.0.0.1:55473/live",
      "jdbc:postgresql://localhost:55473/other_test",
      "jdbc:postgresql://127.0.0.1:55473/other_test?options=unsafe"
    ).foreach(url => intercept[IllegalArgumentException](DataReplay.checkedTarget(url)))

  test("an import consumes next's earlier export when its bytes differ from master's archive"):
    val imported = DataReplay.requests("DataOracleSuite")(1)
    assertEquals(imported.bodyFrom, Some(0))
    val nextExport = Vector[Byte](1, 0, -1)
    assertNotEquals(imported.input, nextExport)
    assertEquals(DataReplay.inputFor(imported, Vector(DataReplay.Answer(200, nextExport))), nextExport)
    val _ = intercept[IllegalArgumentException](DataReplay.inputFor(imported, Vector.empty))

  test("unknown scenarios and absent steps fail instead of skipping their prerequisites"):
    val _ = intercept[FailException](DataReplay.scenario("absent"))
    intercept[IllegalArgumentException](DataReplay.rebuild(suite, -1)(prepare)((_, _) => ()))
