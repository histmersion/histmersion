package com.histmersion
package server

import api.catalogue.periods.PeriodsOperations
import domain.catalogue.periods.{
  HistoricalPeriod,
  PeriodoDataset,
  PeriodService,
  PeriodsSources,
  PostgresPeriodRepository,
  SkippedPeriod
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.database.{Instance, TestDatabase}
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.Uri
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.Locale

final class PeriodsRoutesSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def resource(name: String): String =
    val stream = getClass.getResourceAsStream(s"/periods/$name")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  final private case class Listed(id: String, label: String, region: Option[String], start: Long, end: Long)

  private def field(json: Json, name: String): Json = json.asObject.flatMap(_(name)).getOrElse(Json.Null)

  private def listed(json: Json): Listed =
    def year(name: String): Long =
      field(field(json, "period"), name).asNumber.flatMap(_.toLong).getOrElse(fail(s"no period $name"))
    Listed(
      id = field(json, "id").asString.getOrElse(fail("a period without an id")),
      label = field(json, "label").asString.getOrElse(fail("a period without a label")),
      region = field(json, "region").asString,
      start = year("start"),
      end = year("end")
    )

  private def lowered(text: String): String = text.toLowerCase(Locale.ROOT)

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

  test("seeded and imported periods read over REST and MCP: filters select the listing, one period its family"):
    TestDatabase.scratch("periods_oracle") { settings =>
      TestDatabase.opened(settings, Instance.Holder("periods-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val periods =
          PeriodService(database.transactor, PostgresPeriodRepository(), PeriodService.Site(TestLibraryDefaults.clock))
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
          TestLibraryComposition
            .Boot(reference, Vector(loopback), TestLibraryDefaults.owner)
            .composition(periods, sources)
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
            def got(path: String): (Int, String) =
              val target = Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad path $path"))
              val answer = basicRequest.get(target).send(backend)
              (answer.code.code, answer.body.fold(identity, identity))
            def read(path: String): Json =
              val (status, text) = got(path)
              assertEquals(status, 200, s"$path answered $text")
              parsed(text)
            def tool(name: String, arguments: Json): String =
              val answer = basicRequest
                .post(uri"http://127.0.0.1:${binding.port}/mcp")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .body(toolCall(name, arguments))
                .send(backend)
              val text = answer.body.fold(identity, identity)
              assertEquals(answer.code.code, 200, text)
              toolAnswer(text)
            val every = read("/api/periods").asArray.toVector.flatten
            val all = every.map(listed)
            assertEquals(all.map(_.id).distinct.size, all.size)
            assert(all.size > 150, all.size.toString)
            val ids = all.map(_.id).toSet
            assert(
              Set("zzqauth", "zzqauthbronze", "zzqauthlba", "zzqauthiron", "zzqother", "zzqother01").subsetOf(ids),
              "the imported periods are listed"
            )
            every.foreach(period =>
              field(period, "parentId").asString.foreach(parent => assert(ids(parent), s"$parent is listed"))
            )
            assert(all.forall(period => period.start <= period.end), "every span starts before it ends")
            def selected(query: String): Vector[String] =
              read(s"/api/periods?$query").asArray.toVector.flatten.map(listed(_).id)
            def containing(text: String)(period: Listed): Boolean = lowered(period.label).contains(lowered(text))
            def overlapping(from: Long, to: Long)(period: Listed): Boolean = period.start <= to && period.end >= from
            assertEquals(selected("q=bronze"), all.filter(containing("bronze")).map(_.id))
            assertEquals(selected("q=Zzq"), all.filter(containing("Zzq")).map(_.id))
            assertEquals(
              selected("region=Zzqland"),
              all.filter(_.region.map(lowered).contains("zzqland")).map(_.id)
            )
            assertEquals(selected("from=-1500&to=-1300"), all.filter(overlapping(from = -1500L, to = -1300L)).map(_.id))
            assertEquals(
              selected("q=bronze&from=-2000&to=-1800"),
              all
                .filter(period => containing("bronze")(period) && overlapping(from = -2000L, to = -1800L)(period))
                .map(_.id)
            )
            assert(selected("q=bronze").nonEmpty && selected("region=Zzqland").nonEmpty)
            Vector("zzqauthlba", "zzqauthbronze").foreach { id =>
              val family = read(s"/api/periods/$id")
              val own = every.find(listed(_).id == id).getOrElse(fail(s"$id is not listed"))
              assertEquals(field(family, "period"), own, id)
              val parent = field(own, "parentId").asString
              assertEquals(
                field(family, "parent").asObject.map(_ => listed(field(family, "parent")).id),
                parent,
                id
              )
              assertEquals(
                field(family, "children").asArray.toVector.flatten.map(listed(_).id).toSet,
                every.filter(field(_, "parentId").asString.contains(id)).map(listed(_).id).toSet,
                id
              )
            }
            val (missing, refusal) = got("/api/periods/zz_none")
            assertEquals(missing, 404, refusal)
            val problem = field(parsed(refusal), "problems").asArray.toVector.flatten
            assertEquals(problem.map(field(_, "group")), Vector(Json.fromString("period")), refusal)
            assertEquals(problem.map(field(_, "case")), Vector(Json.fromString("Missing")), refusal)
            val zzq = tool("periods", parsed("""{"q":"Zzq"}"""))
            assert(zzq.startsWith(s"### ${selected("q=Zzq").size} period(s)"), zzq)
            selected("q=Zzq").foreach(id => assert(zzq.contains(s"`$id`"), id))
            val bronze = tool("periods", parsed("""{"from":-1500,"to":-1300,"q":"bronze"}"""))
            val both =
              all.filter(period => containing("bronze")(period) && overlapping(from = -1500L, to = -1300L)(period))
            assert(bronze.startsWith(s"### ${both.size} period(s)"), bronze)
            both.foreach(period => assert(bronze.contains(s"`${period.id}`"), period.id))
            val one = tool("period", parsed("""{"id":"zzqauthlba"}"""))
            assert(one.startsWith("### Zzq Late Bronze Age `zzqauthlba`"), one)
            assert(one.contains("1600 BCE–1200 BCE") && one.contains("`zzqauthbronze`"), one)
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
      PeriodoDataset.parse(body, TestLibraryDefaults.periodsBounds).fold(problems => fail(problems.toString), identity)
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
