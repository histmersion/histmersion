package com.histmersion
package server

import api.library.acquisition.{AcquireOperations, Discovered, Ingested, Requested}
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
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration
import java.util.UUID

final class IdentifierIngestSuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String): (Int, String) =
    val response = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .contentType("application/json")
      .body(body)
      .send(client)
    (response.code.code, response.body.merge)

  private def served[A](database: Database)(
      use: (SyncBackend, Int, LibraryComposition, AcquireReplayFixture, UpstreamQuotaService) -> A
  ): A =
    val fixture = AcquireReplayFixture()
    val quotas = UpstreamQuotaService(database.transactor, PostgresUpstreamQuotaRepository(), TestLibraryDefaults.clock)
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
      TestLibraryDefaults.clock,
      new Serial.Pause:
        def await(duration: Duration): Unit = assertEquals(duration, Duration.ZERO)
    )
    val sources = LibraryStores.stored(database)
    val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), TestLibraryDefaults.clock)
    val attempts = AttemptService(database.transactor, PostgresAttemptRepository(), worklist)
    val converter = new Converter:
      def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
        Right(
          Converter.Document(
            readFromString[Body.Text](
              writeToString(
                Json.fromString(
                  s"# Converted ${original.name.shown}\n\nA body of ${original.bytes.size.shown} bytes.\n\n![fig](assets/zq-fig.png)\n"
                )
              )
            ),
            Converter.Pages(2),
            Converter.Images(1)
          )
        )
    val composition = TestLibraryComposition
      .Boot(
        fixture.reference,
        Vector(Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback"))),
        TestLibraryDefaults.owner,
        upstreams = fixture.http,
        fetching = fixture.fetching(budgets),
        acquireItems = Some(worklist),
        acquireAttempts = Some(attempts),
        assessments =
          Some(AssessmentService(database.transactor, PostgresAssessmentRepository(), TestLibraryDefaults.clock))
      )
      .serving(
        sources = sources,
        findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
        citations = CitationService(
          database.transactor,
          PostgresEdgeRepository(),
          CitationService.Site(
            sources,
            Articles.none,
            LibraryStores.settings.graph.depth,
            LibraryStores.settings.graph.maxDepth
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

  final private case class Expected(
      citekey: String,
      created: Boolean,
      fetched: Option[String],
      edges: Int,
      steps: Vector[String]
  )

  private val found: Vector[String] = Vector("metadata", "fetch", "references", "store", "assess")
  private val licensed: Vector[String] = Vector("metadata", "fetch", "references", "store", "licence", "assess")
  private val missed: Vector[String] = Vector("metadata", "fetch", "chain", "references", "store", "assess")

  test("ingesting by DOI, arXiv id or citekey writes sources, originals, edges, licences and queued OCR on Postgres"):
    TestDatabase.scratch("a2identifier", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a2-ingest")) { database =>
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
          def stored(key: Citekey): Option[String] =
            composition.sources.get(key).toOption.flatMap(_.sha256).map(_.shown)
          def ingest(body: String, expected: Expected): Ingested =
            val (status, response) = sent(client, port, method = "POST", path = "/api/acquire/ingest", body = body)
            assertEquals(status, 200, body)
            val result = readFromString[Ingested](response)
            assertEquals(result.citekey.shown, expected.citekey, body)
            val key = Citekey.lift.parsed(result.citekey).getOrElse(fail(body))
            assertEquals(result.created == Ingested.Created(literal = true), expected.created, body)
            assertEquals(result.pdf.map(_.source.shown), expected.fetched, body)
            assertEquals(result.edgesAdded.shown.toInt, expected.edges, body)
            assertEquals(result.steps.map(_.step.shown), expected.steps, body)
            val missing = expected.steps.contains("chain")
            assertEquals(result.dropIn.isDefined, missing, body)
            assertEquals(
              result.steps.find(_.step.shown == "fetch").map(_.ok == Ingested.Ok(literal = true)),
              Some(!missing),
              body
            )
            val job = result.steps
              .find(_.step.shown == "store")
              .map(_.detail.shown)
              .filter(_.contains("queued OCR job "))
              .map(_.split("queued OCR job ")(1).takeWhile(_ != ' '))
            assertEquals(job.isDefined, expected.fetched.isDefined, body)
            job.foreach { written =>
              val id: Id[Job] = Id.of[Job](UUID.fromString(written))
              val pending = composition.ingestQueue.pending(id).getOrElse(fail("no pending ingest"))
              assertEquals(pending.asked.citekey.shown, expected.citekey)
              val done = composition.ingestQueue.process(id)(using writer).getOrElse(fail("no completion"))
              assertEquals(done.kind.shown, "ingest")
              assertEquals(done.progress.map(_.shown), Some("2 page(s)"))
              assertEquals(stored(key), Some(pending.original.sha256.shown))
              val original = basicRequest
                .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/${expected.citekey}/original"))
                .response(asByteArrayAlways)
                .send(client)
              assertEquals(original.code.code, 200)
              assertEquals(
                Some(Upload.Bytes.copied(Content.ofVector(original.body.toVector).toBytes)),
                composition.originals
                  .read(pending.original.sha256)
                  .toOption
                  .flatten
                  .map(_.bytes)
              )
              assert(composition.sources.body(pending.asked.citekey).exists(_.chunks.nonEmpty))
            }
            result

          val opened = Expected("zqauthor2019_roads", created = true, Some("unpaywall"), 1, licensed)
          val _ = ingest("""{"id":"10.5555/zq.open"}""", opened)
          val firstCopy = stored(Citekey("zqauthor2019_roads"))
          val (readStatus, writtenSource) =
            sent(client, port, method = "GET", path = "/api/sources/zqauthor2019_roads", body = "")
          assertEquals(readStatus, 200)
          val written = field(readFromString[Json](writtenSource), "source").getOrElse(fail("no source"))
          def text(name: String): Option[String] = field(written, name).flatMap(_.asString)
          assertEquals(text("title"), Some("Tin roads of Zqland"))
          assertEquals(text("doi"), Some("10.5555/zq.open"))
          assertEquals(text("venue"), Some("Journal of Zq Studies"))
          assertEquals(text("summary"), Some("Zq abstract."))
          assertEquals(text("provenance"), Some("unpaywall"))
          assertEquals(text("status"), Some("current"))
          assertEquals(field(written, "year").flatMap(_.asNumber).flatMap(_.toInt), Some(2019))
          assertEquals(
            field(written, "authors").flatMap(_.asArray).map(_.flatMap(_.asString).toVector),
            Some(Vector("Ann Zqauthor", "Bo Zqwriter"))
          )
          assert(text("ocrMarkdown").exists(_.startsWith("# Converted ")))
          val again = ingest(
            """{"id":"10.5555/zq.open"}""",
            Expected("zqauthor2019_roads", created = false, None, 1, found)
          )
          assert(again.steps.exists(_.detail.shown.startsWith("skipped")), again.steps)
          assertEquals(stored(Citekey("zqauthor2019_roads")), firstCopy)
          val _ = ingest(
            """{"id":"10.5555/zq.open","refetch":true}""",
            Expected("zqauthor2019_roads", created = false, Some("unpaywall"), 1, found)
          )
          val _ = ingest(
            """{"id":"10.5555/zq.licensed"}""",
            Expected(
              "zqlicence2020_licensed",
              created = true,
              Some("zq-shelf"),
              0,
              licensed
            )
          )
          val _ = ingest(
            """{"id":"10.5555/zq.licensed","refetch":true}""",
            Expected("zqlicence2020_licensed", created = false, Some("zq-shelf"), 0, found)
          )
          val _ = ingest(
            """{"id":"arxiv:2101.00001"}""",
            Expected("zqarx2021_preprint", created = true, Some("arxiv"), 0, found)
          )
          val _ = ingest(
            """{"id":"10.5555/zq.closed"}""",
            Expected("zqreader2021_closed", created = true, None, 0, missed)
          )
          val _ = ingest(
            """{"id":"10.5555/zq.gold"}""",
            Expected(
              "zqgold2022_gold",
              created = true,
              None,
              0,
              Vector("metadata", "fetch", "chain", "references", "store", "acquire", "assess")
            )
          )
          val _ = ingest(
            """{"id":"10.5555/zq.closed","legalOnly":true,"citekey":"zqa_legal"}""",
            Expected("zqa_legal", created = true, None, 0, missed)
          )
          val unknown = sent(
            client,
            port,
            method = "POST",
            path = "/api/acquire/ingest",
            body = """{"id":"10.5555/zq.unknown"}"""
          )
          assertEquals(unknown._1, 400)
          val byHand = ingest(
            """{"id":"10.5555/zq.unknown","citekey":"zqa_byhand"}""",
            Expected("zqa_byhand", created = true, None, 0, missed)
          )
          assertEquals(byHand.title, None)
          val _ = ingest("""{"id":"zqa_ref"}""", Expected("zqmaker1995_copper", created = true, None, 0, missed))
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
            field(readFromString[Json](response), "result").getOrElse(fail("no MCP result"))
          def toolText(result: Json): String = field(result, "content")
            .flatMap(_.asArray)
            .flatMap(_.headOption)
            .flatMap(field(_, "text"))
            .flatMap(_.asString)
            .getOrElse(fail("no MCP text"))
          Vector(
            """{"id":"10.5555/zq.later"}""" -> "### Ingested `zqlater2024_later`",
            """{"id":"10.5555/zq.closed","legalOnly":true}""" -> "### Updated `zqreader2021_closed`"
          ).foreach { (body, heading) =>
            val result = tool(body)
            assertNotEquals(field(result, "isError").flatMap(_.asBoolean), Some(true), body)
            assertEquals(toolText(result).linesIterator.nextOption(), Some(heading), body)
          }
          assert(stored(Citekey("zqlater2024_later")).isEmpty)
          assert(composition.sources.get(Citekey("zqlater2024_later")).isRight)
          val refused = tool("""{"id":"10.5555/zq.closed","legalOnly":false}""")
          assertEquals(field(refused, "isError").flatMap(_.asBoolean), Some(true))
          assertEquals(fixture.unauthorised.get(), 0)
          assertEquals(fixture.requests.get().count(_.startsWith("https://api.core.ac.uk/")), 6)
          val items =
            composition.worklist.list(Worklist.Scope.Open)(using writer).fold(_ => fail("no browser item"), identity)
          assertEquals(items.map(_.topic), Vector(Some(Worklist.Topic("browser download"))))
          val recorded: Map[Worklist.Id, Vector[Attempt]] =
            composition.attempts.of(items.map(_.id))(using writer).fold(problem => fail(problem.toString), identity)
          assertEquals(recorded.valuesIterator.flatten.map(_.outcome).toVector, Vector(Attempt.Outcome.NoCopy))
          assertEquals(
            recorded.valuesIterator.flatten.map(_.generation).toVector,
            Vector(composition.fetching.generation)
          )
          val everything = ingest(
            """{"id":"10.5555/zq.closed","legalOnly":false}""",
            Expected("zqreader2021_closed", created = false, None, 0, missed)
          )
          assert(everything.steps.exists(_.detail.shown.contains("zq-unauthorised")), everything.steps)
          assertEquals(fixture.unauthorised.get(), 1)
          val _ = ingest(
            """{"id":"10.5555/zq.closed","arxiv":"2101.00002"}""",
            Expected("zqreader2021_closed", created = false, Some("arxiv"), 0, found)
          )
          assertEquals(fixture.requests.get().count(_.startsWith("https://api.core.ac.uk/")), 6)
        }
      }
    }
