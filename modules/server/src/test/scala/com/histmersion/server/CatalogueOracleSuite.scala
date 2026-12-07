package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.domain.catalogue.periods.{
  HistoricalPeriod,
  PeriodService,
  PeriodsSources,
  PostgresPeriodRepository
}
import com.histmersion.domain.catalogue.places.{PlaceService, PostgresPlaceRepository}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.database.{Database, DatabaseSettings, Instance, TestDatabase}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import java.sql.{Connection, DriverManager}
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class CatalogueOracleSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def canonical(json: Json): String =
    json.asObject match
      case Some(obj) =>
        obj.fields.sortBy(_._1).map((key, value) => s""""$key":${canonical(value)}""").mkString("{", ",", "}")
      case None =>
        json.asArray match
          case Some(arr) => arr.map(canonical).mkString("[", ",", "]")
          case None      => writeToString(json)(using JsonCodec.jsonValueCodec)

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private val TimeRe =
    "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r

  private def normalised(value: Json): Json =
    value.asString match
      case Some(text) =>
        if TimeRe.pattern.matcher(text).matches() then Json.fromString("TS") else value
      case None =>
        value.asArray match
          case Some(arr) => Json.fromValues(arr.map(normalised))
          case None      =>
            value.asObject match
              case Some(obj) =>
                Json.fromJsonObject(JsonObject(obj.fields.map((key, inner) => key -> normalised(inner))))
              case None => value

  private def normalisedText(text: String): String =
    TimeRe.replaceAllIn(text, "TS")

  private def toolCall(tool: String, arguments: Json): String =
    val args = writeToString(arguments)(using JsonCodec.jsonValueCodec)
    s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$args}}"""

  private def toolAnswer(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    parsed(payload).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(fail(s"no tool text in $body"))

  private def withScratch[A](suite: String)(use: (DatabaseSettings, Database, Connection) => A): A =
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("catalogue-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try use(settings, database, connection)
        finally connection.close()
      }
    }

  test("the catalogue fixture loads into next's schema, and the plan names every step of the ten files"):
    withScratch("catalogue_oracle") { (_, _, connection) =>
      val statement = connection.createStatement()
      try
        val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
        Vector(
          "places",
          "place_names",
          "place_overrides",
          "place_relations",
          "place_footprints",
          "place_aliases",
          "sources",
          "findings",
          "finding_places",
          "periods",
          "events",
          "event_catalogue",
          "corrections",
          "attestations"
        ).foreach { table =>
          val rows = statement.executeQuery(s"SELECT count(*) FROM public.$table")
          val _ = rows.next()
          assert(rows.getLong(1) > 0, s"$table is empty after the fixture")
        }
      finally statement.close()
      assertEquals(CatalogueOracle.plan.map(_._1).toSet, CatalogueOracle.allSteps.toSet)
      assertEquals(CatalogueOracle.plan.map(_._1).size, CatalogueOracle.allSteps.size)
      assertEquals(
        CatalogueOracle.plan.count(_._2 == CatalogueOracle.Verdict.Same),
        CatalogueOracle.steps("periods").size + CatalogueOracle.steps("places").size +
          CatalogueOracle.s3WriteHeaders.size
      )
    }

  test("every read-only line next serves replays over HTTP on the fixture: the periods and places reads and tools"):
    withScratch("catalogue_oracle_reads") { (_, database, connection) =>
      val _ = connection.createStatement().execute(CatalogueOracle.resource("fixture.sql"))
      val periods =
        PeriodService(
          database.transactor,
          PostgresPeriodRepository(),
          PeriodService.Site(TestComposition.clock)
        )
      val places =
        PlaceService(
          database.transactor,
          PostgresPlaceRepository(),
          PlaceService.Site(modernFrom = Year(1500L))
        )
      val sources = PeriodsSources(
        seedDocument = () => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        collections = Vector.empty
      )
      val composition =
        TestComposition(reference, Vector(loopback), TestComposition.owner)
          .composition(places, TestComposition.placesLimits, periods, sources)
      val options = composition.options
      val served = composition.served.toList
      Scope.supervised {
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        def mcp(tool: String, arguments: Json): String =
          val answer = basicRequest
            .post(Uri.parse(s"http://127.0.0.1:${binding.port}/mcp").getOrElse(fail("bad /mcp")))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(toolCall(tool, arguments))
            .send(backend)
          val actual = answer.body.fold(identity, identity)
          assertEquals(answer.code.code, 200, actual)
          normalisedText(toolAnswer(actual)).stripSuffix("\n")
        try
          CatalogueOracle.plan
            .collect { case (step, CatalogueOracle.Verdict.Same) if step.file != "written" => step }
            .foreach { step =>
              step.header match
                case s"GET $path" =>
                  val target =
                    Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path"))
                  val answer = basicRequest.get(target).send(backend)
                  val actual = answer.body.fold(identity, identity)
                  val expectedStatus = step.body.takeWhile(_ != ' ')
                  val expectedBody = step.body.drop(expectedStatus.length).trim
                  assertEquals(answer.code.code, expectedStatus.toInt, s"$path answered $actual")
                  if expectedStatus == "404" then
                    val error =
                      parsed(actual).asObject.getOrElse(fail(s"$path did not answer an error object: $actual"))
                    assertEquals(error("outcome").flatMap(_.asString), Some("NotFound"), actual)
                    val problems = error("problems").flatMap(_.asArray).toVector.flatten
                    assertEquals(problems.size, 1, actual)
                    val problem =
                      problems.head.asObject.getOrElse(fail(s"$path did not answer a problem object: $actual"))
                    val group =
                      if step.file == "places" then "place" else "period"
                    assertEquals(problem("group").flatMap(_.asString), Some(group), actual)
                    assertEquals(problem("case").flatMap(_.asString), Some("Missing"), actual)
                  else if expectedStatus == "400" then
                    val error =
                      parsed(actual).asObject.getOrElse(fail(s"$path did not answer an error object: $actual"))
                    assertEquals(error("outcome").flatMap(_.asString), Some("Usage"), actual)
                    val problems = error("problems").flatMap(_.asArray).toVector.flatten
                    assertEquals(problems.size, 1, actual)
                    val problem =
                      problems.head.asObject.getOrElse(fail(s"$path did not answer a problem object: $actual"))
                    assertEquals(problem("group").flatMap(_.asString), Some("place"), actual)
                    assertEquals(problem("case").flatMap(_.asString), Some("UnknownPick"), actual)
                  else
                    assertEquals(
                      canonical(normalised(parsed(actual))),
                      canonical(normalised(parsed(expectedBody))),
                      path
                    )
                case s"tool periods $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val (tool, arguments) =
                    obj("id") match
                      case Some(id) =>
                        ("period", Json.fromJsonObject(JsonObject(Vector("id" -> id))))
                      case None =>
                        (
                          "periods",
                          Json.fromJsonObject(JsonObject(obj.fields.map {
                            case ("query", value) => "q" -> value; case kv => kv
                          }))
                        )
                  assertEquals(mcp(tool, arguments), step.body.stripSuffix("\n"), s"tool $tool $args")
                case s"tool places $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val (tool, arguments) =
                    obj("id") match
                      case Some(id) =>
                        ("place", Json.fromJsonObject(JsonObject(Vector("id" -> id))))
                      case None =>
                        (
                          "places",
                          Json.fromJsonObject(JsonObject(obj.fields.map {
                            case ("query", value) => "q" -> value
                            case ("name", value)  => "q" -> value
                            case kv               => kv
                          }))
                        )
                  assertEquals(mcp(tool, arguments), step.body.stripSuffix("\n"), s"tool $tool $args")
                case s"tool place_names $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val arguments = Json.fromJsonObject(JsonObject(obj.fields.map {
                    case ("placeId", value) => "place" -> value
                    case kv                 => kv
                  }))
                  assertEquals(
                    mcp("place_names", arguments),
                    step.body.stripSuffix("\n"),
                    s"tool place_names $args"
                  )
                case other => fail(s"unknown same-planned block: $other")
            }
        finally backend.close()
      }
    }

  test("the places' hand-curated writes replay over HTTP on the rewound fixture, answering as master recorded"):
    withScratch("catalogue_oracle_writes") { (_, database, connection) =>
      val statement = connection.createStatement()
      try
        val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
        val _ = statement.execute(CatalogueOracle.resource("rewind-writes.sql"))
      finally statement.close()
      val periods =
        PeriodService(
          database.transactor,
          PostgresPeriodRepository(),
          PeriodService.Site(TestComposition.clock)
        )
      val places =
        PlaceService(
          database.transactor,
          PostgresPlaceRepository(),
          PlaceService.Site(modernFrom = Year(1500L))
        )
      val sources = PeriodsSources(
        seedDocument = () => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        collections = Vector.empty
      )
      val composition =
        TestComposition(reference, Vector(loopback), TestComposition.owner)
          .composition(places, TestComposition.placesLimits, periods, sources)
      val options = composition.options
      val served = composition.served.toList
      val requests: Map[String, (String, String)] = Map(
        "places add" -> (
          "/api/places",
          """{"label":"Zzcamp","kind":"site","lon":36.4,"lat":39.9,"source":"a survey map","id":"zz_camp","names":["Zzlager"],"lang":"de","periodStart":-1350,"periodEnd":-1250}"""
        ),
        "places add, refused" -> ("/api/places", """{"label":"","kind":"site","lon":1,"lat":2,"source":"x"}"""),
        "places name add" -> ("/api/places/zz_hill/names", """{"name":"Zzhill Höyük","lang":"tr"}"""),
        "places name add 2" -> ("/api/places/zz_port/names", """{"name":"Old Zzport"}"""),
        "places name remove" -> ("/api/places/zz_port/names/remove", """{"name":"Old Zzport"}"""),
        "places name remove, imported" -> ("/api/places/zz_hill/names/remove", """{"name":"Zzhügel","lang":"de"}"""),
        "places override kind and period" -> (
          "/api/places/zz_well/override",
          """{"kind":"site","periodStart":-1500,"periodEnd":-1100,"reason":"the excavation report dates the well"}"""
        ),
        "places override point" -> (
          "/api/places/zz_port/override",
          """{"pointLat":39.25,"pointLon":35.55,"reason":"the harbour survey"}"""
        ),
        "places merge" -> (
          "/api/places/zz_mound_dup/merge",
          """{"into":"zz_mound","reason":"one tell, two records"}"""
        ),
        "places remove" -> ("/api/places/zz_lonely/remove", """{"reason":"a phantom"}"""),
        "places rename" -> ("/api/places/zz_camp/rename", """{"to":"zz_camp_north"}""")
      )
      val refusedCases: Map[String, String] =
        Map("places add, refused" -> "MissingField", "places name remove, imported" -> "NameByHand")
      Scope.supervised {
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        try
          CatalogueOracle.plan
            .collect { case (step, CatalogueOracle.Verdict.Same) if step.file == "written" => step }
            .foreach { step =>
              val (path, requestBody) =
                requests.getOrElse(step.header, fail(s"no replay request for ${step.header}"))
              val target =
                Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path"))
              val answer = basicRequest
                .post(target)
                .header("Content-Type", "application/json")
                .body(requestBody)
                .send(backend)
              val actual = answer.body.fold(identity, identity)
              val expectedStatus = step.body.takeWhile(_ != ' ')
              assertEquals(answer.code.code, expectedStatus.toInt, s"${step.header} answered $actual")
              val expectedBody = step.body.drop(expectedStatus.length).trim
              if expectedStatus == "400" then
                val error = parsed(actual).asObject.getOrElse(fail(s"${step.header} did not answer an error: $actual"))
                assertEquals(error("outcome").flatMap(_.asString), Some("Usage"), actual)
                val problems = error("problems").flatMap(_.asArray).toVector.flatten
                assertEquals(problems.size, 1, actual)
                val problem =
                  problems.head.asObject.getOrElse(fail(s"${step.header} did not answer a problem: $actual"))
                assertEquals(problem("group").flatMap(_.asString), Some("place"), actual)
                assertEquals(
                  problem("case").flatMap(_.asString),
                  Some(refusedCases.getOrElse(step.header, fail(s"no expected case for ${step.header}"))),
                  actual
                )
              else
                assertEquals(
                  canonical(normalised(parsed(actual))),
                  canonical(normalised(parsed(expectedBody))),
                  step.header
                )
            }
        finally backend.close()
      }
    }
