package com.histmersion
package server

import api.library.acquisition.{AcquireOperations, Discovered, Requested}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import domain.library.Citekey
import domain.library.acquisition.{
  AcquireRoutes,
  AssessmentService,
  Attempt,
  AttemptService,
  CoreQuota,
  PostgresAssessmentRepository,
  PostgresAttemptRepository,
  PostgresUpstreamQuotaRepository,
  PostgresWorklistRepository,
  UpstreamQuotaService,
  Worklist,
  WorklistService
}
import domain.library.citations.{Articles, CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.ingest.{Converter, Originals, Upload}
import domain.library.sources.{Body, Source as LibrarySource}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.{Database, Instance, TestDatabase}
import util.jobs.Job
import util.runtime.{Live, Scope, Serial}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration
import java.util.UUID

import scala.io.Source

final class IdentifierIngestReplaySuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private val answers = OracleAnswer(Map.empty)

  private def blocks: Map[String, String] =
    val resource = Source.fromResource("oracle/acquisition/ingest.txt")
    try OracleAnswer.blocks(resource.mkString).map(block => block.name -> block.answer).toMap
    finally resource.close()

  private def expected(name: String): String =
    blocks
      .getOrElse(name, fail(s"no oracle step $name"))
      .linesIterator
      .filterNot(_.startsWith("  > GET "))
      .mkString("\n")

  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def chain(text: String): String = text
    .split("; ")
    .toVector
    .filter(_.matches("[^\\s:]+: .*"))
    .filterNot(_.startsWith("zq-unauthorised:"))
    .map(_.takeWhile(_ != ':'))
    .mkString("; ")

  private def projected(json: Json): Json = json match
    case Json.Obj(obj) =>
      val isChain = obj("step").flatMap(_.asString).contains("chain")
      Json.Obj(JsonObject(obj.fields.filterNot(_._1 == "spoolPath").map {
        case ("detail", Json.Str(text)) if isChain => "detail" -> Json.fromString(chain(text))
        case (key, value)                          => key -> projected(value)
      }))
    case Json.Arr(values) =>
      Json.Arr(
        values
          .filterNot(value =>
            field(value, "step").flatMap(_.asString).contains("licence") &&
              field(value, "detail").flatMap(_.asString).contains("recorded cc-by")
          )
          .map(projected)
      )
    case Json.Str(text) =>
      Json.fromString(
        text
          .replaceAll(" for TMP/acq-acquire/[^ ]+/paper.pdf", "")
          .replace(", licence cc-by", "")
          .replace("https://repo.zq.example", "http://127.0.0.1:PORT")
          .replace("from repo.zq.example", "from 127.0.0.1")
          .replace("https://arxiv.org/pdf/", "http://127.0.0.1:PORT/arxiv/pdf/")
          .replace("from arxiv.org", "from 127.0.0.1")
          .replace(":18476/", ":PORT/")
      )
    case value => value

  private def compared(ours: String, theirs: String, clue: String): Unit =
    assertEquals(projected(readFromString[Json](ours)), projected(readFromString[Json](theirs)), clue)

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String): (Int, String) =
    val response = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .contentType("application/json")
      .body(body)
      .send(client)
    (response.code.code, response.body.merge)

  private def served[A](database: Database)(
      use: (SyncBackend, Int, Composition, AcquireReplayFixture, UpstreamQuotaService) -> A
  ): A =
    val fixture = AcquireReplayFixture()
    val quotas = UpstreamQuotaService(database.transactor, PostgresUpstreamQuotaRepository(), TestComposition.clock)
    val limits = CoreQuota.Limits(
      CoreQuota.Count(1000L),
      CoreQuota.Count(6L),
      CoreQuota.Count(6L),
      CoreQuota.Count(1L),
      CoreQuota.Count(1L),
      exhaustedPause = Duration.ofSeconds(60L),
      maxWait = Duration.ZERO
    )
    val budgets = CoreBudget.Lender(
      quotas,
      Live.fixed(limits),
      TestComposition.clock,
      new Serial.Pause:
        def await(duration: Duration): Unit = assertEquals(duration, Duration.ZERO)
    )
    val sources = LibraryOracleServer.stored(database)
    val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), TestComposition.clock)
    val attempts = AttemptService(database.transactor, PostgresAttemptRepository(), worklist)
    val converter = new Converter:
      def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
        Right(
          Converter.Document(
            readFromString[Body.Text](
              writeToString(
                Json.fromString(
                  s"# Converted ${original.name.shown}\n\nA body of ${original.bytes.size.shown} bytes (quality: false).\n\n![fig](assets/zq-fig.png)\n"
                )
              )
            ),
            Converter.Pages(2),
            Converter.Images(1)
          )
        )
    val composition = TestComposition(
      fixture.reference,
      Vector(Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback"))),
      TestComposition.owner,
      upstreams = fixture.http,
      fetching = fixture.fetching(budgets),
      acquireItems = Some(worklist),
      acquireAttempts = Some(attempts),
      assessments = Some(AssessmentService(database.transactor, PostgresAssessmentRepository(), TestComposition.clock))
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
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(composition.served.toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try use(client, binding.port, composition, fixture, quotas)
      finally client.close()
    }

  test("master's DOI and arXiv ingest answers write sources, originals, edges, licences and queued OCR on Postgres"):
    TestDatabase.scratch("a2ingest", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a2-ingest-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        served(database) { (client, port, composition, fixture, quotas) =>
          val reader = AcquireRoutes(
            composition.acquireControllers,
            Authorizer(new Authorizer.Policy:
              def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
          )
          val ask = Requested.Ingest(Discovered.Text("10.5555/zq.open"), None, None, None, None)
          Vector(AcquireOperations.Ingest, AcquireOperations.AgentIngest).foreach { operation =>
            assertEquals(
              reader.answer(operation, ask, Principal.Local).left.toOption.map(_.toVector.map(_.outcome)),
              Some(Vector(Outcome.Refused))
            )
          }
          val put = sent(
            client,
            port,
            method = "PUT",
            path = "/api/sources/zqa_ref",
            body = """{"title":"Copper of Zqisles","authors":["Cy Zqmaker"],"year":1995,"doi":"10.5555/zq.ref1"}"""
          )
          assertEquals(put._1, 200)
          def ingest(name: String, body: String): Unit =
            val (status, response) = sent(client, port, "POST", "/api/acquire/ingest", body)
            val oracle = expected(name).split("\njob: ", 2)
            assertEquals(status, oracle(0).take(3).toInt, name)
            if status == 200 then
              compared(ours = answers.of(status, response).drop(4), theirs = oracle(0).drop(4), clue = name)
              val result = readFromString[Json](response)
              val key = field(result, "citekey").flatMap(_.asString).getOrElse(fail("no citekey"))
              val job = field(result, "steps")
                .flatMap(_.asArray)
                .toVector
                .flatten
                .flatMap(step => field(step, "detail").flatMap(_.asString))
                .find(_.contains("queued OCR job "))
                .map(_.split("queued OCR job ")(1).takeWhile(_ != ' '))
              assertEquals(job.isDefined, oracle.length == 2, name)
              job.foreach { written =>
                val id: Id[Job] = Id.of[Job](UUID.fromString(written))
                val pending = composition.ingestQueue.pending(id).getOrElse(fail("no pending ingest"))
                val theirs = readFromString[Json](oracle(1).drop(4))
                assertEquals(field(theirs, "sha256").flatMap(_.asString), Some(pending.original.sha256.shown), name)
                assertEquals(pending.asked.citekey.shown, key)
                val done = composition.ingestQueue.process(id)(using writer).getOrElse(fail("no completion"))
                assertEquals(done.kind.shown, "ingest")
                assertEquals(done.progress.map(_.shown), Some("2 page(s)"))
                val original = basicRequest
                  .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/$key/original"))
                  .response(asByteArrayAlways)
                  .send(client)
                assertEquals(original.code.code, 200)
                assertEquals(
                  Some(Upload.Bytes.copied(IArray.from(original.body))),
                  composition.originals
                    .read(pending.original.sha256)
                    .toOption
                    .flatten
                    .map(_.bytes)
                )
                assert(composition.sources.body(pending.asked.citekey).exists(_.chunks.nonEmpty))
              }
          ingest(name = "ingest 10.5555/zq.open (an open copy)", body = """{"id":"10.5555/zq.open"}""")
          val (readStatus, writtenSource) = sent(client, port, "GET", "/api/sources/zqauthor2019_roads", "")
          val inherited = Set("illustration", "creator", "uid")
          assertEquals(
            LibraryWrittenReplay.trimmed(answers.of(readStatus, writtenSource), inherited),
            LibraryWrittenReplay.trimmed(expected("the source written"), inherited)
          )
          ingest(name = "ingest 10.5555/zq.open again (the original kept)", body = """{"id":"10.5555/zq.open"}""")
          ingest(name = "ingest 10.5555/zq.open --refetch", body = """{"id":"10.5555/zq.open","refetch":true}""")
          ingest(
            name = "ingest 10.5555/zq.licensed (a plugin's copy with its licence)",
            body = """{"id":"10.5555/zq.licensed"}"""
          )
          ingest(
            name = "ingest 10.5555/zq.licensed --refetch (the licence kept)",
            body = """{"id":"10.5555/zq.licensed","refetch":true}"""
          )
          ingest(name = "ingest arxiv:2101.00001", body = """{"id":"arxiv:2101.00001"}""")
          ingest(name = "ingest 10.5555/zq.closed (no copy)", body = """{"id":"10.5555/zq.closed"}""")
          ingest(name = "ingest 10.5555/zq.gold (a refusing host)", body = """{"id":"10.5555/zq.gold"}""")
          ingest(
            name = "ingest 10.5555/zq.closed --legal-only --citekey zqa_legal",
            body = """{"id":"10.5555/zq.closed","legalOnly":true,"citekey":"zqa_legal"}"""
          )
          ingest(name = "ingest 10.5555/zq.unknown", body = """{"id":"10.5555/zq.unknown"}""")
          ingest(
            name = "ingest 10.5555/zq.unknown --citekey zqa_byhand",
            body = """{"id":"10.5555/zq.unknown","citekey":"zqa_byhand"}"""
          )
          ingest(name = "ingest zqa_ref (by citekey)", body = """{"id":"zqa_ref"}""")
          val invalid =
            sent(
              client,
              port,
              method = "POST",
              path = "/api/acquire/ingest",
              body = """{"id":"10.5555/zq.open","citekey":"Bad Key"}"""
            )
          assertEquals(invalid._1, 400)
          assertEquals(
            composition.sources.get(Citekey("zqlicence2020_licensed")).map(_.licence),
            Right(Some(LibrarySource.Licence("CC BY 4.0")))
          )
          assertEquals(
            composition.sources.get(Citekey("zqauthor2019_roads")).map(_.licence),
            Right(Some(LibrarySource.Licence("cc-by")))
          )
          assertEquals(composition.sources.edges(Citekey("zqauthor2019_roads")).map(_.outgoing.size), Right(1))
          assertEquals(quotas.state().map(_.lookupTokens), Right(CoreQuota.Count(6L)))
          assertEquals(fixture.requests.get().count(_.startsWith("https://api.core.ac.uk/")), 6)
          def tool(body: String): Json =
            val (_, response) = sent(
              client,
              port,
              "POST",
              "/mcp",
              s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"ingest_doi","arguments":{"body":$body}}}"""
            )
            readFromString[Json](response)
          Vector(
            "mcp ingest_doi" -> """{"id":"10.5555/zq.later"}""",
            "mcp ingest_doi --legalOnly" -> """{"id":"10.5555/zq.closed","legalOnly":true}"""
          ).foreach { (name, body) =>
            val result = field(tool(body), "result").getOrElse(fail("no MCP result"))
            val text = field(result, "content")
              .flatMap(_.asArray)
              .flatMap(_.headOption)
              .flatMap(field(_, "text"))
              .flatMap(_.asString)
              .getOrElse(fail("no MCP text"))
            def projectedMarkdown(value: String): String = value.linesIterator
              .map { line =>
                if line.startsWith("- ✗ **chain** — ") then
                  "- ✗ **chain** — " + chain(line.stripPrefix("- ✗ **chain** — "))
                else line
              }
              .mkString("\n")
            assertEquals(projectedMarkdown(text), projectedMarkdown(expected(name)), name)
          }
          val refused =
            field(tool("""{"id":"10.5555/zq.closed","legalOnly":false}"""), "result").getOrElse(fail("no refusal"))
          assertEquals(field(refused, "isError").flatMap(_.asBoolean), Some(true))
          assertEquals(fixture.unauthorised.get(), 0)
          assertEquals(fixture.requests.get().count(_.startsWith("https://api.core.ac.uk/")), 6)
          val items = composition.worklist.list(Worklist.Scope.Open)(using writer).getOrElse(fail("no browser item"))
          assertEquals(items.map(_.topic), Vector(Some(Worklist.Topic("browser download"))))
          val recorded: Map[Worklist.Id, Vector[Attempt]] =
            composition.attempts.of(items.map(_.id))(using writer).fold(problem => fail(problem.toString), identity)
          assertEquals(recorded.valuesIterator.flatten.map(_.outcome).toVector, Vector(Attempt.Outcome.NoCopy))
          assertEquals(
            recorded.valuesIterator.flatten.map(_.generation).toVector,
            Vector(composition.fetching.generation)
          )
        }
      }
    }
