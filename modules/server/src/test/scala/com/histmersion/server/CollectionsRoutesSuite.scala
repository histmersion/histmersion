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

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.net.URI
import java.security.MessageDigest
import java.util.{HexFormat, UUID}

final class CollectionsRoutesSuite extends FunSuite:
  import CollectionsRoutesSuite.*

  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def at(json: Json, path: String*): Json =
    path.foldLeft(json)((inside, name) => inside.asObject.flatMap(_(name)).getOrElse(fail(s"no field $name")))
  private def text(json: Json, path: String*): String = at(json, path*).asString.getOrElse(fail("not text"))
  private def list(json: Json, path: String*): Vector[Json] =
    at(json, path*).asArray.map(_.toVector).getOrElse(fail("not a list"))
  private def number(json: Json, path: String*): Long =
    at(json, path*).asNumber.flatMap(_.toLong).getOrElse(fail("not a number"))
  private def texts(json: Json, path: String*): Vector[String] =
    list(json, path*).map(_.asString.getOrElse(fail("not text")))
  private def citekeys(json: Json, path: String*): Vector[String] = list(json, path*).map(text(_, "citekey"))

  private def seed(composition: Composition^): Unit =
    given Granted.LibraryWrite = writer
    seeded.foreach { source =>
      val wireKey = readFromString[WireCitekey](s"\"${source.citekey}\"")
      val _ = value(
        composition.writingControllers.put(
          wireKey,
          readFromString[WireSource.Put](source.put),
          WireSource.Strict(literal = false),
          Caller.direct(Principal.Local)
        )
      )
      if source.original then
        val upload =
          Upload(Upload.Name("paper.pdf"), Upload.Bytes.copied(Content.utf8(s"%PDF fixture ${source.citekey}").toBytes))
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

  private def served[A](database: Database)(use: (Client, Composition, CollectionsFixture) -> A): A =
    value(Files.temporary(Location.Scratch) {
      val files = summon[Files^]
      val _ = value(files.write(Key("metadata.db"), Content.utf8("fixture")))
      val fixture = CollectionsFixture(files.path(Key.Root))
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
        val backend = DefaultSyncBackend()
        try use(Client(backend, binding.port), composition, fixture)
        finally backend.close()
      }
    })

  private def scenario(use: (Client, Composition, CollectionsFixture) -> Unit): Unit =
    TestDatabase.scratch("collectionsroutes", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("collections-routes")) { database =>
        val _ = value(database.migrate())
        served(database)(use)
      }
    }

  private def ok(answer: (Int, String)): Json =
    assertEquals(answer._1, 200, answer._2)
    readFromString[Json](answer._2)

  private def refused(answer: (Int, String), status: Int, saying: String): Unit =
    assertEquals(answer._1, status, answer._2)
    val problems = list(readFromString[Json](answer._2), "problems")
    assert(problems.exists(problem => text(problem, "text").contains(saying)), answer._2)

  test("the collections, their gaps, pushes, archive.org's items and an import, over REST and MCP, on one library"):
    scenario { (client, composition, fixture) =>
      listed(client, fixture)
      gaps(client)
      pushes(client)
      archived(client, fixture)
      tools(client)
      imported(client, composition, fixture)
    }

  private def listed(client: Client, fixture: CollectionsFixture): Unit = {
    val listed = list(ok(client.get("/api/collections")))
    assertEquals(listed.map(text(_, "name")), Vector("archive-org", "calibre"))
    assert(listed.forall(at(_, "reachable").asBoolean.contains(true)), listed.toString)
    assertEquals(texts(listed.head, "capabilities"), Vector("read"))
    val calibre = ok(client.get("/api/collections/calibre"))
    assertEquals(calibre, listed(1))
    assert(Set("read", "add", "update").subsetOf(texts(calibre, "capabilities").toSet), calibre.toString)
    val found = ok(client.get("/api/collections/calibre/search?q=Bronze"))
    assertEquals(number(found, "total"), 2L)
    val entries = list(found, "entries")
    assertEquals(entries.map(text(_, "id")), Vector("1", "6"))
    assertEquals(
      entries.map(entry => (text(entry, "title"), texts(entry, "authors"), number(entry, "year"))),
      Vector(
        ("Bronze Age tin and its trade", Vector("Sharon R. Stocker"), 2019L),
        ("Bronze Age warfare", Vector("Robert Drews"), 1993L)
      )
    )
    assertEquals(text(entries.head, "identifiers", "doi"), "10.1/zzcal.1")
    assertEquals(entries.map(texts(_, "formats")), Vector(Vector("pdf"), Vector("epub")))
    assert(
      fixture.commands.get().exists(arguments => arguments.map(_.shown).containsSlice(Vector("--search", "Bronze"))),
      fixture.commands.get().toString
    )
    val audit = ok(client.get("/api/collections/calibre/audit"))
    assertEquals(number(audit, "checked"), 0L)
    assertEquals(list(audit, "findings"), Vector.empty)
  }

  private def gaps(client: Client): Unit = {
    val gaps = ok(client.get("/api/collections/calibre/gaps"))
    assertEquals(citekeys(gaps, "gaps"), seeded.map(_.citekey).sorted)
    assertEquals(number(gaps, "total"), seeded.size.toLong)
    assertEquals(number(gaps, "count"), seeded.count(_.original).toLong)
    assertEquals(number(gaps, "uncounted"), seeded.count(!_.original).toLong)
    list(gaps, "gaps").foreach { gap =>
      val source = seeded.find(_.citekey == text(gap, "citekey")).getOrElse(fail("an unseeded gap"))
      assertEquals(at(gap, "storedOriginal"), Json.fromBoolean(source.original))
      assertEquals(at(gap, "counted"), Json.fromBoolean(source.original))
      assertEquals(text(gap, "original"), if source.original then "stored" else "none")
      assertEquals(at(gap, "calibreId"), Json.Null)
    }
    def prefix(size: Int): Vector[Seeded] = seeded.sortBy(_.citekey).take(size)
    val dry = ok(client.post("/api/collections/calibre/sync")("""{"limit":3}"""))
    assertEquals(at(dry, "applied"), Json.fromBoolean(false))
    assertEquals(citekeys(dry, "gaps", "gaps"), prefix(3).map(_.citekey))
    assertEquals(number(dry, "gaps", "total"), 3L)
    assertEquals(number(dry, "gaps", "count"), prefix(3).count(_.original).toLong)
    assertEquals(list(dry, "pushes"), Vector.empty)
    val applied = ok(client.post("/api/collections/calibre/sync")("""{"apply":true,"limit":2}"""))
    assertEquals(at(applied, "applied"), Json.fromBoolean(true))
    assertEquals(citekeys(applied, "gaps", "gaps"), prefix(2).map(_.citekey))
    assertEquals(number(applied, "gaps", "count"), prefix(2).count(_.original).toLong)
    val acquire = ok(client.get("/api/acquire/calibre/gaps?limit=3"))
    assertEquals(citekeys(acquire, "gaps"), prefix(3).map(_.citekey))
    assertEquals(number(acquire, "count"), 3L)
  }

  private def pushes(client: Client): Unit = {
    refused(
      client.post("/api/collections/calibre/push")("""{"citekey":"zqa_upload"}"""),
      status = 400,
      saying = ""
    )
    refused(
      client.post("/api/collections/calibre/push")("""{"citekey":"zqa_nodoi"}"""),
      status = 404,
      saying = "'zqa_nodoi': no original stored"
    )
    val meta = ok(client.get("/api/acquire/calibre/meta?citekey=zqa_cited"))
    assertEquals(text(meta, "citekey"), "zqa_cited")
    assertEquals(text(meta, "title"), "The harbour at Zqcove")
    assertEquals(texts(meta, "authors"), Vector("Bo Zqwriter"))
    assertEquals(text(meta, "doi"), "10.5555/zq.cited")
    assertEquals(number(meta, "year"), 2001L)
    assertEquals(text(meta, "summary"), "A study: The harbour at Zqcove.")
    assertEquals(at(meta, "calibreId"), Json.Null)
    assertEquals(at(meta, "storedOriginal"), Json.fromBoolean(false))
    assertEquals(
      at(ok(client.get("/api/acquire/calibre/meta?citekey=zqa_upload")), "storedOriginal"),
      Json.fromBoolean(true)
    )
    refused(client.get("/api/acquire/calibre/meta?citekey=No%20Key"), status = 400, saying = "a citekey")
    val pushed = ok(client.post("/api/acquire/calibre/pushed")("""{"citekey":"zqa_cited","calibreId":"77"}"""))
    assertEquals(
      (text(pushed, "citekey"), text(pushed, "calibreId"), at(pushed, "ok")),
      ("zqa_cited", "77", Json.fromBoolean(true))
    )
    assertEquals(text(ok(client.get("/api/acquire/calibre/meta?citekey=zqa_cited")), "calibreId"), "77")
    refused(
      client.post("/api/acquire/calibre/pushed")("""{"citekey":"zqa_missing","calibreId":"78"}"""),
      status = 404,
      saying = "no source has this citekey"
    )
  }

  private def archived(client: Client, fixture: CollectionsFixture): Unit = {
    val searched = fixture.requests.get().size
    val found = ok(client.get("/api/acquire/archive/search?q=zq"))
    assertEquals(text(found, "query"), "zq")
    assertEquals(number(found, "count"), 2L)
    val items = list(found, "items")
    assertEquals(items.map(text(_, "identifier")), Vector("zqbook", "zqlent"))
    assertEquals(items.map(at(_, "lendingOnly")), Vector(Json.fromBoolean(false), Json.fromBoolean(true)))
    assertEquals(
      (text(items.head, "title"), texts(items.head, "creator"), number(items.head, "year")),
      ("A Zq book", Vector("Ivy Zqbook"), 1911L)
    )
    assertEquals(
      fixture.requests.get().drop(searched).map(url => URI.create(url).getPath),
      Vector("/advancedsearch.php", "/metadata/zqbook", "/metadata/zqlent")
    )
    assertEquals(ok(client.get("/api/acquire/archive/info?id=zqbook")), items.head)
    assertEquals(ok(client.get("/api/acquire/archive/info?id=zqlent")), items(1))
    val before = fixture.requests.get().size
    val (status, error) = client.post("/api/acquire/archive/import")("""{"id":"zqlent"}""")
    assertEquals(status, 403, error)
    assert(error.contains("lending-only"), error)
    assertEquals(
      fixture.requests.get().drop(before).map(url => URI.create(url).getPath),
      Vector("/metadata/zqlent")
    )
  }

  private def imported(client: Client, composition: Composition, fixture: CollectionsFixture): Unit = {
    val imported = ok(client.post("/api/acquire/archive/import")("""{"id":"zqbook"}"""))
    assertEquals(text(imported, "citekey"), "zqbook1911_book")
    assertEquals(at(imported, "created"), Json.fromBoolean(true))
    assertEquals(text(imported, "title"), "A Zq book")
    assertEquals(number(imported, "pdf", "bytes"), CollectionsFixture.pdf.toBytes.length.toLong)
    assertEquals(text(imported, "pdf", "source"), "archive_org")
    val steps = list(imported, "steps")
    assertEquals(steps.map(text(_, "step")), Vector("metadata", "fetch", "store"))
    assert(steps.forall(at(_, "ok").asBoolean.contains(true)), steps.toString)
    assert(fixture.requests.get().exists(url => URI.create(url).getPath == "/download/zqbook/zqbook.pdf"))
    val jobText = steps
      .flatMap(step => at(step, "detail").asString)
      .find(_.contains("queued OCR job "))
      .map(_.split("queued OCR job ")(1).takeWhile(_ != ' '))
      .getOrElse(fail("no queued job"))
    val id = Id.of[Job](UUID.fromString(jobText))
    val pending = composition.ingestQueue.pending(id).getOrElse(fail("no queued original"))
    assertEquals(pending.original.sha256.shown, sha256(IArray.genericWrapArray(CollectionsFixture.pdf.toBytes).toArray))
    val done = value(composition.ingestQueue.process(id)(using writer))
    assertEquals(done.kind.shown, "ingest")
    assertEquals(done.progress.map(_.shown), Some("2 page(s)"))
    assert(composition.sources.get(Citekey("zqbook1911_book")).exists(_.sha256.isDefined))
    val gaps = ok(client.get("/api/collections/calibre/gaps"))
    assert(citekeys(gaps, "gaps").contains("zqbook1911_book"), gaps.toString)
    assertEquals(number(gaps, "count"), seeded.count(_.original).toLong + 1L)
  }

  private def tools(client: Client): Unit = {
    val search = client.tool("archive_search")("""{"q":"zq"}""")
    assert(search.contains("2 archive.org item(s)") && search.contains("`zqbook`") && search.contains("`zqlent`"))
    val lent = client.tool("archive_info")("""{"id":"zqlent"}""")
    assert(lent.contains("Lent Zq") && lent.contains("Lending-only item"), lent)
    val refusal = client.tool("archive_import")("""{"body":{"id":"zqlent"}}""")
    assert(refusal.contains("'zqlent' is a lending-only item"), refusal)
    val collections = client.tool("collection_list")("{}")
    assert(collections.contains("(`archive-org`)") && collections.contains("(`calibre`)"), collections)
    val gaps = client.tool("collection_gaps")("""{"name":"calibre"}""")
    assert(gaps.contains(s"${seeded.count(_.original)} source(s) not in Calibre"), gaps)
    seeded.filter(_.original).foreach(source => assert(gaps.contains(s"`${source.citekey}`"), gaps))
    seeded.filterNot(_.original).foreach(source => assert(!gaps.contains(s"`${source.citekey}`"), gaps))
  }

object CollectionsRoutesSuite:
  final case class Seeded(citekey: String, put: String, original: Boolean)

  def seeded: Vector[Seeded] = Vector(
    Seeded(
      citekey = "zqa_upload",
      put = """{"title":"An uploaded Zq study","year":2020,"provenance":"ocr"}""",
      original = true
    ),
    Seeded(
      citekey = "zqa_nodoi",
      put = """{"title":"Undated notes","authors":["Jo Zqnotes"],"year":1990}""",
      original = false
    ),
    Seeded(
      citekey = "zqa_cited",
      put =
        """{"title":"The harbour at Zqcove","authors":["Bo Zqwriter"],"year":2001,"doi":"10.5555/zq.cited","summary":"A study: The harbour at Zqcove."}""",
      original = false
    ),
    Seeded(
      citekey = "zqa_byhand",
      put = """{"title":"zqa_byhand","doi":"10.5555/zq.unknown","provenance":"oa"}""",
      original = false
    ),
    Seeded(citekey = "zqa_dup", put = """{"title":"zqa_dup","provenance":"ocr"}""", original = true),
    Seeded(
      citekey = "zqauthor2019_roads",
      put =
        """{"title":"Tin roads of Zqland","authors":["Ann Zqauthor","Bo Zqwriter"],"year":2019,"doi":"10.5555/zq.open","venue":"Journal of Zq Studies","provenance":"unpaywall"}""",
      original = true
    )
  )

  def sha256(bytes: Array[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

  final class Client(backend: SyncBackend, port: Int):
    private def sent(method: Method, path: String)(body: String): (Int, String) =
      val response = basicRequest
        .method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
        .contentType("application/json")
        .body(body)
        .send(backend)
      (response.code.code, response.body.merge)

    def get(path: String): (Int, String) = sent(Method.GET, path)("")
    def post(path: String)(body: String): (Int, String) = sent(Method.POST, path)(body)

    def tool(name: String)(arguments: String): String =
      val (status, response) =
        post("/mcp")(
          s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
        )
      if status != 200 then throw AssertionError(s"MCP $name answered $status: $response")
      readFromString[Json](response).asObject
        .flatMap(_("result"))
        .flatMap(_.asObject)
        .flatMap(_("content"))
        .flatMap(_.asArray)
        .toVector
        .flatten
        .flatMap(_.asObject.flatMap(_("text")).flatMap(_.asString))
        .mkString("\n")
