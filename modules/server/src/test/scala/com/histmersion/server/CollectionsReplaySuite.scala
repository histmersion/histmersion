package com.histmersion
package server

import api.library.Citekey as WireCitekey
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.{Articles, CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.ingest.{Converter, Originals, Upload}
import domain.library.sources.Body
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.registry.Caller
import util.database.{Database, Instance, TestDatabase}
import util.jobs.Job
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.net.URI
import java.util.UUID

import scala.io.Source

final class CollectionsReplaySuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)
  private def blocks: Map[String, String] =
    val source = Source.fromResource("oracle/acquisition/collections.txt")
    try OracleAnswer.blocks(source.mkString).map(block => block.name -> block.answer).toMap
    finally source.close()
  private def expected(name: String): String = blocks.getOrElse(name, fail(s"no oracle step $name"))
  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))
  private def body(name: String): String = expected(name).linesIterator
    .takeWhile(!_.startsWith("job: "))
    .filterNot(line => line.startsWith("  $ ") || line.startsWith("  > "))
    .mkString("\n")

  private def projected(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.filterNot(_._1 == "spoolPath").map {
        case ("description", Json.Str(text))
            if text.startsWith("The Calibre library at ") || text.startsWith("The local Calibre library;") =>
          "description" -> Json.fromString("configured Calibre library")
        case ("capabilities", Json.Arr(values)) =>
          "capabilities" -> Json
            .Arr(values.filterNot(value => value.asString.exists(text => text == "replace" || text == "set")))
        case ("formats", Json.Arr(values)) =>
          "formats" -> Json.Arr(
            values.map(value =>
              value.asString.fold(value)(text => Json.fromString(text.split('.').lastOption.getOrElse(text)))
            )
          )
        case (name, value) => name -> projected(value)
      }))
    case Json.Arr(values) => Json.Arr(values.map(projected))
    case Json.Str(text)   => Json.fromString(text.replaceAll(" for TMP/acq-acquire/[^ ]+/paper.pdf", ""))
    case value            => value

  private def compared(name: String, status: Int, response: String): Unit =
    val theirs = body(name)
    val oracle = OracleAnswer(Map.empty)
    assertEquals(
      oracle.of(status, writeToString(projected(readFromString[Json](response)))),
      oracle.of(theirs.take(3).toInt, writeToString(projected(readFromString[Json](theirs.drop(4))))),
      name
    )

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String = ""): (Int, String) =
    val response = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .contentType("application/json")
      .body(body)
      .send(client)
    (response.code.code, response.body.merge)

  private def rendered(text: String): String = text.linesIterator
    .takeWhile(line => !line.startsWith("_Push them with"))
    .filterNot(line => line.startsWith("  $ ") || line.startsWith("  > "))
    .map {
      case line if line.startsWith("The Calibre library at ") || line.startsWith("The local Calibre library;") =>
        "configured Calibre library"
      case line => line.replace(", replace", "").replace(", set", "")
    }
    .mkString("\n")
    .trim
    .stripPrefix("_")
    .stripSuffix("_")

  private def tool(client: SyncBackend, port: Int, name: String, arguments: String): String =
    val (status, response) = sent(
      client,
      port,
      "POST",
      "/mcp",
      s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
    )
    assertEquals(status, 200)
    field(readFromString[Json](response), "result")
      .flatMap(result => field(result, "content"))
      .flatMap(_.asArray)
      .toVector
      .flatten
      .flatMap(content => field(content, "text").flatMap(_.asString))
      .mkString("\n")

  private def seed(composition: Composition^): Unit =
    given Granted.LibraryWrite = writer
    val rows = field(readFromString[Json](body("calibre gaps").drop(4)), "gaps")
      .flatMap(_.asArray)
      .getOrElse(fail("no oracle gaps"))
    rows.foreach { row =>
      val fields = row.asObject.getOrElse(fail("not an object"))
      val key = fields("citekey").flatMap(_.asString).getOrElse(fail("no citekey"))
      val wireKey = readFromString[WireCitekey](writeToString(Json.fromString(key)))
      val put: Json = Json.Obj(
        JsonObject(
          fields.fields.filterNot(entry => Set("citekey", "isbn", "storedOriginal", "original", "counted")(entry._1))
        )
      )
      val _ = value(
        composition.writingControllers.put(
          wireKey,
          readFromString[WireSource.Put](writeToString(put)),
          WireSource.Strict(literal = false),
          Caller.direct(Principal.Local)
        )
      )
      if fields("storedOriginal").flatMap(_.asBoolean).contains(true) then
        val upload = Upload(Upload.Name("paper.pdf"), Upload.Bytes.copied(Content.utf8(s"%PDF fixture $key").toBytes))
        val sha = value(composition.originals.digest(upload))
        val _ = value(composition.originals.store(upload, sha))
        val _ = value(
          composition.sources.converted(
            Citekey.lift.parsed(wireKey).getOrElse(fail("invalid citekey")),
            Body.Text("A fixture body"),
            sha,
            creator
          )
        )
    }

  private def served[A](database: Database)(use: (SyncBackend, Int, Composition, CollectionsReplayFixture) -> A): A =
    value(Files.temporary(Location.Scratch) {
      val files = summon[Files^]
      val _ = value(files.write(Key("metadata.db"), Content.utf8("fixture")))
      val fixture = CollectionsReplayFixture(files.path(Key.Root))
      val sources = LibraryOracleServer.stored(database)
      val converter = new Converter:
        def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
          Right(Converter.Document(Body.Text("Converted archive fixture"), Converter.Pages(2), Converter.Images(1)))
      val composition = TestComposition(
        fixture.reference,
        Vector(Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback"))),
        TestComposition.owner,
        plugins = Live.fixed(fixture.plugins)
      ).serving(
        sources = sources,
        findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
        citations = CitationService(
          database.transactor,
          PostgresEdgeRepository(),
          CitationService.Site(
            sources,
            Articles.none,
            LibraryOracleServer.settings.graph.depth,
            LibraryOracleServer.settings.graph.maxDepth
          )
        ),
        converter = converter
      )
      seed(composition)
      Scope.supervisedWith(composition) {
        val binding = summon[Scope].lendingWith(composition)(
          NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
        )
        val client = DefaultSyncBackend()
        try use(client, binding.port, composition, fixture)
        finally client.close()
      }
    })

  test("master's collections oracle replays through Postgres, the guarded plugins and HTTP"):
    TestDatabase.scratch("collectionsreplay", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("collections-oracle")) { database =>
        val _ = value(database.migrate())
        served(database) { (client, port, composition, fixture) =>
          def get(name: String, path: String): Unit =
            val (status, response) = sent(client, port, "GET", path)
            compared(name = name, status, response = response)
          def post(name: String, path: String, body: String): String =
            val (status, response) = sent(client, port, "POST", path, body)
            compared(name = name, status, response = response)
            response
          def rejected(name: String, method: String, path: String, payload: String): Unit =
            val (status, response) = sent(client, port, method, path, payload)
            assertEquals(status, body(name).take(3).toInt, name)
            assert(field(readFromString[Json](response), "problems").flatMap(_.asArray).exists(_.nonEmpty), name)
          get(name = "collections", path = "/api/collections")
          get(name = "calibre", path = "/api/collections/calibre")
          get(name = "calibre search Bronze", path = "/api/collections/calibre/search?q=Bronze")
          get(name = "calibre gaps", path = "/api/collections/calibre/gaps")
          get(name = "calibre audit", path = "/api/collections/calibre/audit")
          rejected(
            name = "calibre push zqa_upload",
            method = "POST",
            path = "/api/collections/calibre/push",
            payload = """{"citekey":"zqa_upload"}"""
          )
          rejected(
            name = "calibre push zqa_nodoi (no original)",
            method = "POST",
            path = "/api/collections/calibre/push",
            payload = """{"citekey":"zqa_nodoi"}"""
          )
          val _ = post(name = "calibre sync (dry)", path = "/api/collections/calibre/sync", body = """{"limit":3}""")
          val _ =
            post(
              name = "calibre sync --apply --limit 2",
              path = "/api/collections/calibre/sync",
              body = """{"apply":true,"limit":2}"""
            )
          get(name = "acquire calibre gaps --limit 3", path = "/api/acquire/calibre/gaps?limit=3")
          get(name = "acquire calibre meta zqa_cited", path = "/api/acquire/calibre/meta?citekey=zqa_cited")
          rejected(
            name = "acquire calibre meta (bad)",
            method = "GET",
            path = "/api/acquire/calibre/meta?citekey=No%20Key",
            payload = ""
          )
          val _ = post(
            name = "acquire calibre pushed zqa_cited",
            path = "/api/acquire/calibre/pushed",
            body = """{"citekey":"zqa_cited","calibreId":"77"}"""
          )
          rejected(
            name = "acquire calibre pushed zqa_missing",
            method = "POST",
            path = "/api/acquire/calibre/pushed",
            payload = """{"citekey":"zqa_missing","calibreId":"78"}"""
          )
          get(name = "archive search zq", path = "/api/acquire/archive/search?q=zq")
          get(name = "archive info zqbook", path = "/api/acquire/archive/info?id=zqbook")
          get(name = "archive info zqlent", path = "/api/acquire/archive/info?id=zqlent")
          val before = fixture.requests.get().size
          val (refused, error) = sent(client, port, "POST", "/api/acquire/archive/import", """{"id":"zqlent"}""")
          assertEquals(refused, 403)
          assert(error.contains("lending-only"))
          assertEquals(
            fixture.requests.get().drop(before).map(url => URI.create(url).getPath),
            Vector("/metadata/zqlent")
          )
          val imported =
            post(name = "archive import zqbook", path = "/api/acquire/archive/import", body = """{"id":"zqbook"}""")
          val jobText = field(readFromString[Json](imported), "steps")
            .flatMap(_.asArray)
            .toVector
            .flatten
            .flatMap(step => field(step, "detail").flatMap(_.asString))
            .find(_.contains("queued OCR job "))
            .map(_.split("queued OCR job ")(1).takeWhile(_ != ' '))
            .getOrElse(fail("no queued job"))
          val id = Id.of[Job](UUID.fromString(jobText))
          val pending = composition.ingestQueue.pending(id).getOrElse(fail("no queued original"))
          val expectedJob =
            readFromString[Json](expected("archive import zqbook").split("\njob: ", 2)(1).linesIterator.next().drop(4))
          assertEquals(field(expectedJob, "sha256").flatMap(_.asString), Some(pending.original.sha256.shown))
          val done = value(composition.ingestQueue.process(id)(using writer))
          assertEquals(done.kind.shown, "ingest")
          assertEquals(done.progress.map(_.shown), Some("2 page(s)"))
          assert(composition.sources.get(Citekey("zqbook1911_book")).exists(_.sha256.isDefined))
          def mcp(step: String, name: String, arguments: String): Unit =
            assertEquals(
              rendered(tool(client, port, name = name, arguments = arguments)),
              rendered(expected(step)),
              step
            )
          mcp(step = "mcp archive search", name = "archive_search", arguments = """{"q":"zq"}""")
          mcp(step = "mcp archive id", name = "archive_info", arguments = """{"id":"zqlent"}""")
          mcp(step = "mcp archive import lent", name = "archive_import", arguments = """{"body":{"id":"zqlent"}}""")
          mcp(step = "mcp collection list", name = "collection_list", arguments = "{}")
          mcp(step = "mcp collection gaps", name = "collection_gaps", arguments = """{"name":"calibre"}""")
        }
      }
    }
