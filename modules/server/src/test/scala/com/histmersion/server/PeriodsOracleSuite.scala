package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.domain.catalogue.periods.{
  HistoricalPeriod,
  PeriodoDataset,
  PeriodService,
  PeriodsSources,
  PostgresPeriodRepository,
  SkippedPeriod
}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.Uri
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.sync.NettySyncServer

final class PeriodsOracleSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def resource(name: String): String =
    val stream = getClass.getResourceAsStream(s"/periods/$name")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  private def oracle: String =
    val stream = getClass.getResourceAsStream("/oracle/catalogue/periods.txt")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  final private case class Block(header: String, body: String)

  private def blocks: Vector[Block] =
    val lines = oracle.linesIterator.toVector
    val starts = lines.indices.filter(lines(_).startsWith("== "))
    starts.map { start =>
      val end = starts.find(_ > start).getOrElse(lines.size)
      Block(lines(start).stripPrefix("== ").trim, body = lines.slice(start + 1, end).mkString("\n"))
    }.toVector

  private def canonical(json: Json): String =
    json.asObject match
      case Some(obj) =>
        obj.fields.sortBy(_._1).map((key, value) => s""""$key":${canonical(value)}""").mkString("{", ",", "}")
      case None =>
        json.asArray match
          case Some(arr) => arr.map(canonical).mkString("[", ",", "]")
          case None      => writeToString(json)(using JsonCodec.jsonValueCodec)

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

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

  test("the periods oracle replays: the seed, the import, every read over REST and every tool over MCP"):
    TestDatabase.scratch("periods_oracle") { settings =>
      TestDatabase.opened(settings, Instance.Holder("periods-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val periods =
          PeriodService(database.transactor, PostgresPeriodRepository(), PeriodService.Site(TestComposition.clock))
        val sources = PeriodsSources(
          seedDocument = () =>
            summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]]
              .decode(resource("periodo-seed.json")) match
              case DecodeResult.Value(body) => Right(body)
              case _: DecodeResult.Failure  => fail("the bundled seed did not decode"),
          download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
          collections = Vector.empty
        )
        val composition =
          TestComposition(reference, Vector(loopback), TestComposition.owner).composition(periods, sources)
        val options = composition.options
        val served = composition.served.toList
        Scope.supervised {
          val server = NettySyncServer(options).host("127.0.0.1").port(0)
          val binding = summon[Scope].lending(server.addEndpoints(served).start())
          val backend = DefaultSyncBackend()
          try
            val seeded = basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/periods/seed").send(backend)
            assertEquals(seeded.code.code, 200, seeded.body.fold(identity, identity))
            val dump = resource("periodo_dump.json")
            val imported = basicRequest
              .post(uri"http://127.0.0.1:${binding.port}/api/periods/import?dataset=local")
              .contentType("text/plain")
              .body(dump)
              .send(backend)
            assertEquals(imported.code.code, 200, imported.body.fold(identity, identity))
            blocks.foreach { block =>
              block.header match
                case s"GET $path" =>
                  val target =
                    Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path"))
                  val answer = basicRequest.get(target).send(backend)
                  val actual = answer.body.fold(identity, identity)
                  val expectedStatus = block.body.takeWhile(_ != ' ')
                  val expectedBody = block.body.drop(expectedStatus.length).trim
                  assertEquals(answer.code.code, expectedStatus.toInt, s"$path answered $actual")
                  if expectedStatus == "404" then
                    val error =
                      parsed(actual).asObject.getOrElse(fail(s"$path did not answer an error object: $actual"))
                    assertEquals(error("outcome").flatMap(_.asString), Some("NotFound"), actual)
                    val problems = error("problems").flatMap(_.asArray).toVector.flatten
                    assertEquals(problems.size, 1, actual)
                    val problem =
                      problems.head.asObject.getOrElse(fail(s"$path did not answer a problem object: $actual"))
                    assertEquals(problem("group").flatMap(_.asString), Some("period"), actual)
                    assertEquals(problem("case").flatMap(_.asString), Some("Missing"), actual)
                  else assertEquals(canonical(parsed(actual)), canonical(parsed(expectedBody)), path)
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
                  val answer = basicRequest
                    .post(uri"http://127.0.0.1:${binding.port}/mcp")
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .body(toolCall(tool, arguments))
                    .send(backend)
                  val actual = answer.body.fold(identity, identity)
                  assertEquals(answer.code.code, 200, actual)
                  assertEquals(toolAnswer(actual).stripSuffix("\n"), block.body.stripSuffix("\n"), s"tool $tool $args")
                case other => fail(s"unknown oracle block: $other")
            }
          finally backend.close()
        }
      }
    }

  test("the bundled seed reads cleanly: only the two Palaeolithic data errors are skipped, every parent is in it"):
    val body =
      summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]]
        .decode(resource("periodo-seed.json")) match
        case DecodeResult.Value(found) => found
        case _: DecodeResult.Failure   => fail("the bundled seed did not decode")
    val dataset =
      PeriodoDataset.parse(body, TestComposition.periodsBounds).fold(problems => fail(problems.toString), identity)
    assertEquals(
      dataset.skipped.map(skipped => skipped.id.shown -> skipped.reason),
      Vector(
        "p0m64tdgpvd" -> SkippedPeriod.Reason.OutOfRange,
        "p0m64tdp282" -> SkippedPeriod.Reason.OutOfRange
      )
    )
    assert(dataset.version.exists(_.shown.toInt >= 2), dataset.version.toString)
    val ids = dataset.authorities.flatMap(authority => authority.id.shown +: authority.periods.map(_.id.shown)).toSet
    assert(ids.size > 150, ids.size.toString)
    assert(dataset.presets.size >= 100, dataset.presets.size.toString)
    val skippedIds = dataset.skipped.map(_.id.shown).toSet
    dataset.parents.foreach { (child, parent) =>
      if !skippedIds.contains(child.shown) then
        assert(ids.contains(child.shown) && ids.contains(parent.shown), s"${child.shown} → ${parent.shown}")
    }
