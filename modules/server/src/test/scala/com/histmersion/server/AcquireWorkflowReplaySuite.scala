package com.histmersion
package server

import config.library.{CandidateSweepConfig, DiscoveryConfig}
import config.settings.Layers
import domain.automation.subjects.{PostgresSubjectRepository, SubjectService}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.*
import domain.library.citations.{Articles, CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.ingest.PostgresQueueItemRepository
import domain.library.ingest.QueueItemService
import domain.library.ingest.{AcquisitionItems, Converter, Originals}
import domain.library.sources.{Body, Source as LibrarySource}
import kernel.Secret
import util.database.SharedState
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.http.Header
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.runtime.{Live, Scope, Serial}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Duration, Instant, LocalDate}
import java.util.{Random, UUID}

import scala.io.Source
import scala.util.Try

final class AcquireWorkflowReplaySuite extends FunSuite:
  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  private def blocks: Map[String, String] =
    OracleAnswer.blocks(resource("oracle/acquisition/acquire.txt")).map(block => block.name -> block.answer).toMap
  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def projected(json: Json): Json = json match
    case Json.Str(value) if Try(Instant.parse(value)).isSuccess   => Json.fromString("TS")
    case Json.Str(value) if Try(LocalDate.parse(value)).isSuccess => Json.fromString("DAY")
    case Json.Str(value) if Try(UUID.fromString(value)).isSuccess => Json.fromString("UUID")
    case Json.Arr(values)                                         => Json.Arr(values.map(projected))
    case Json.Obj(fields)                                         =>
      val check = fields("checkedAt").isDefined
      val manual = fields("kind").flatMap(_.asString).contains("manual")
      Json.obj(fields.fields.filterNot(_._1 == "basemap").sortBy(_._1).map { (key, value) =>
        key -> (if key == "reason" && check then Json.fromString("typed rationale")
                else if key == "lastError" && !value.isNull then Json.fromString("unavailable")
                else if key == "surface" && manual then Json.Null
                else if key == "notes" then
                  Json.Arr(
                    value.asArray
                      .getOrElse(Vector.empty)
                      .map(_ => Json.fromString("unavailable index retains its watermark"))
                  )
                else projected(value))
      }*)
    case Json.Null | Json.Bool(_) | Json.Num(_) | Json.Str(_) => json

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String): (Int, String) =
    val response = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .contentType("application/json")
      .body(body)
      .send(client)
    response.code.code -> response.body.merge

  private def compared(
      client: SyncBackend,
      port: Int,
      name: String,
      method: String,
      path: String,
      body: String = ""
  ): Json =
    val (status, text) = sent(client, port, method, path, body)
    val expected = blocks.getOrElse(name, fail(name)).split("\njob:|\n  >", 2).headOption.getOrElse(fail(name))
    assertEquals(status, expected.take(3).toInt, name)
    val actual = readFromString[Json](text)
    if status == 200 then assertEquals(projected(actual), projected(readFromString[Json](expected.drop(4))), name)
    else assert(field(actual, "problems").flatMap(_.asArray).exists(_.nonEmpty), name)
    actual

  private def tool(client: SyncBackend, port: Int, name: String, arguments: String): String =
    val response = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
      .header("Content-Type", "application/json")
      .header("Accept", "application/json, text/event-stream")
      .body(s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}""")
      .send(client)
    assertEquals(response.code.code, 200)
    val json = readFromString[Json](response.body.merge)
    field(json, "result")
      .flatMap(field(_, "content"))
      .flatMap(_.asArray)
      .toVector
      .flatten
      .flatMap(field(_, "text").flatMap(_.asString))
      .mkString("\n")

  private def markdown(text: String): String = text.replaceAll("\\d{4}-\\d{2}-\\d{2}", "DAY").trim

  private def sweepMarkdown(text: String): String = markdown(text).linesIterator
    .map { line =>
      if line.startsWith("- **core") then "CORE unavailable note"
      else if line.startsWith("- core query ") then "CORE unread watch retains its watermark"
      else line
    }
    .mkString("\n")

  private def queueMarkdown(text: String): String = markdown(text).linesIterator
    .map(line => if line.startsWith("  - _checked ") then "  - _typed rationale_" else line)
    .mkString("\n")

  private def about(client: SyncBackend, port: Int, block: String, key: String): Unit =
    val (status, body) = sent(client, port, "GET", "/api/about", "")
    assertEquals(status, 200)
    val actual = field(readFromString[Json](body), key).getOrElse(fail(key))
    val expected = readFromString[Json](blocks(block).drop(4))
    def dates(json: Json): Json = json match
      case Json.Str(value)  => Json.fromString(value.replaceAll("\\d{4}-\\d{2}-\\d{2}T[0-9:.]+Z", "TS"))
      case Json.Obj(fields) => Json.obj(fields.fields.map((name, value) => name -> dates(value))*)
      case Json.Arr(values) => Json.Arr(values.map(dates))
      case other            => other
    assertEquals(dates(projected(actual)), dates(projected(expected)), block)

  test("the acquire and candidate workflow replays the unchanged oracle on Postgres without live upstreams"):
    TestDatabase.scratch("a4_workflow", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-workflow-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val fixture = AcquireReplayFixture()
        val layers = Layers
          .of(fixture.reference, Layers.UserFile.none, Map.empty)
          .fold(problem => fail(problem.toString), identity)
        val scholarlySettings =
          DiscoveryConfig.scholarly(layers.resolved).fold(problem => fail(problem.toString), identity)
        val quotas = UpstreamQuotaService(database.transactor, PostgresUpstreamQuotaRepository(), TestComposition.clock)
        val limits = CoreQuota.Limits(
          CoreQuota.Count(20L),
          CoreQuota.Count(6L),
          CoreQuota.Count(2L),
          CoreQuota.Count(1L),
          CoreQuota.Count(1L),
          exhaustedPause = Duration.ofSeconds(60),
          maxWait = Duration.ZERO
        )
        (1 to 6).foreach { _ =>
          val _ = quotas.reserve(limits, CoreQuota.Purpose.Lookup).getOrElse(fail("quota")).getOrElse(fail("quota"))
          val _ = quotas.observe(limits, CoreQuota.Reply.Answered(Map.empty)).getOrElse(fail("quota observation"))
        }
        val budgets = CoreBudget.Lender(
          quotas,
          Live.fixed(limits),
          TestComposition.clock,
          new Serial.Pause:
            def await(duration: Duration): Unit = assertEquals(duration, Duration.ZERO)
        )
        val fetching = fixture.fetching(budgets)
        val sources = LibraryOracleServer.stored(database)
        val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), TestComposition.clock)
        val attempts = AttemptService(database.transactor, PostgresAttemptRepository(), worklist)
        val candidates = CandidateService(database.transactor, PostgresCandidateRepository(), TestComposition.clock)
        val jobState = SharedState(Map.empty[Id[Job], Job])
        val jobs = JobService.InMemory(jobState, TestComposition.clock, Ids(TestComposition.clock, Random(12)))
        val searching = HttpCandidates(
          fixture.http,
          scholarlySettings,
          CandidateSweepConfig.addresses(layers.resolved).fold(problem => fail(problem.toString), identity),
          Live.fixed(Some(Secret(Header.Value("oracle-fixture")))),
          budgets.searching,
          TestComposition.clock
        )
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            Right(
              Converter.Document(Body.Text("Converted synthetic document."), Converter.Pages(1), Converter.Images(0))
            )
        val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("network"))
        val composition = TestComposition(
          fixture.reference + "\nhistmersion.acquire.core { daily-tokens = 6, search-daily-tokens = 2 }",
          Vector(loopback),
          TestComposition.owner,
          subjects = SubjectService(database.transactor, PostgresSubjectRepository()),
          jobService = Some(jobs),
          upstreams = fixture.http,
          fetching = fetching,
          acquireItems = Some(worklist),
          acquireAttempts = Some(attempts),
          assessments =
            Some(AssessmentService(database.transactor, PostgresAssessmentRepository(), TestComposition.clock)),
          candidateSearching = searching,
          candidateStore = Some(candidates),
          quotaStore = Some(quotas)
        ).serving(
          sources,
          FindingService(database.transactor, PostgresFindingRepository(), sources),
          CitationService(
            database.transactor,
            PostgresEdgeRepository(),
            CitationService.Site(
              sources,
              Articles.none,
              LibraryOracleServer.settings.graph.depth,
              LibraryOracleServer.settings.graph.maxDepth
            )
          ),
          converter = converter,
          items = AcquisitionItems(QueueItemService(database.transactor, PostgresQueueItemRepository())),
          queues = QueueService(
            database.transactor,
            PostgresQueueRepository(),
            Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(89)), TestComposition.origin)
          )
        )
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
        val scholarly = HttpScholarly(fixture.http, scholarlySettings)
        Vector(
          Citekey("zqauthor2019_roads") -> Work.Doi("10.5555/zq.open"),
          Citekey("zqwriter2001_harbour") -> Work.Doi("10.5555/zq.cited"),
          Citekey("zqa_ref") -> Work.Doi("10.5555/zq.ref1"),
          Citekey("zqa_legal") -> Work.Doi("10.5555/zq.closed"),
          Citekey("zqlater2024_later") -> Work.Doi("10.5555/zq.later"),
          Citekey("zqgold2022_gold") -> Work.Doi("10.5555/zq.gold")
        ).foreach { (citekey, doi) =>
          val work = scholarly.work(doi).getOrElse(fail("metadata"))
          val _ = sources
            .put(citekey, Acquiring.put(citekey, Some(doi), Some(work), None, Vector.empty), creator)
            .getOrElse(fail("source"))
        }
        val _ = sources
          .converted(
            Citekey("zqauthor2019_roads"),
            Body.Text("Synthetic original."),
            LibrarySource.Sha256("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
            creator
          )
          .getOrElse(fail("original"))
        val gold = scholarly.work(Work.Doi("10.5555/zq.gold")).getOrElse(fail("gold"))
        val goldAnswers = fetching.fetch(
          Fetching.Wanted.of(Some(Work.Doi("10.5555/zq.gold")), None, Some(gold)),
          Fetching.Path.LegalOnly
        ) match
          case Fetching.Fetched.Missing(answers) => answers
          case Fetching.Fetched.Found(_)         => fail("the refusing fixture must not have a copy")
        val _ =
          BrowserAcquiring(worklist, attempts, fetching, Clock.offset(TestComposition.clock, Duration.ofMinutes(-1)))
            .offer(
              gold,
              Work.Doi("10.5555/zq.gold"),
              Citekey("zqgold2022_gold"),
              goldAnswers,
              Creator.Unattributed(Creator.Surface.Rest)
            )
            .getOrElse(fail("browser item"))
        val ledger = worklist
          .add(
            Worklist.Added(
              Worklist.Text("Find the Zq ledger (no DOI)"),
              None,
              Worklist.Status.Open,
              None,
              None,
              None,
              None,
              creator
            )
          )
          .getOrElse(fail("ledger"))
        val _ = worklist
          .edit(
            ledger.id,
            Worklist.Edit(
              Some(Worklist.Status.Done),
              None,
              None,
              Some(Worklist.Reason("ingested as [[zqa_ledger]]")),
              None,
              Some(Worklist.Job("00000000-0000-0000-0000-000000000001")),
              None
            )
          )
          .getOrElse(fail("ledger done"))
        TestDatabase.scripted(suite = "a4_workflow", script = resource("acquisition/goal-prerequisites.sql"))
        Scope.supervisedWith(composition) {
          given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
          val binding = summon[Scope].lendingWith(composition)(
            NettySyncServer(composition.options)
              .host("127.0.0.1")
              .port(0)
              .addEndpoints(composition.served.toList)
              .start()
          )
          val client = DefaultSyncBackend()
          try
            Vector(
              "acquire add (an open copy)" -> "Get 10.5555/zq.open2",
              "acquire add (held already)" -> "Have we 10.5555/zq.open?",
              "acquire add (no legal copy)" -> "Get 10.5555/zq.ref1",
              "acquire add (no copy)" -> "Wanted: doi:10.5555/zq.closed",
              "acquire add (to remove)" -> "Remove me (zq)",
              "acquire add (to close by hand)" -> "A Zq atlas (buy)"
            ).foreach { (name, text) =>
              val topic = if name == "acquire add (no copy)" then ",\"topic\":\"zq\"" else ""
              val _ = compared(
                client,
                binding.port,
                name = name,
                method = "POST",
                path = "/api/queue/acquire",
                body = s"""{"text":"$text"$topic}"""
              )
            }
            val _ =
              compared(
                client,
                binding.port,
                name = "acquire add (blank)",
                method = "POST",
                path = "/api/queue/acquire",
                body = """{"text":" "}"""
              )
            val _ = compared(
              client,
              binding.port,
              name = "acquire done",
              method = "PATCH",
              path = "/api/queue/items/8",
              body = """{"status":"done","reason":"bought"}"""
            )
            Vector("acquire rm", "acquire rm (again)").foreach(name =>
              val _ = compared(client, binding.port, name = name, method = "DELETE", path = "/api/queue/items/7")
            )
            val _ = compared(client, binding.port, name = "acquire list", method = "GET", path = "/api/queue/acquire")
            val _ = compared(
              client,
              binding.port,
              name = "recheck --dry-run",
              method = "POST",
              path = "/api/queue/acquire/recheck",
              body = """{"dryRun":true}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "recheck --id (dry)",
              method = "POST",
              path = "/api/queue/acquire/recheck",
              body = """{"dryRun":true,"id":6}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "recheck",
              method = "POST",
              path = "/api/queue/acquire/recheck",
              body = """{"all":true}"""
            )
            val _ = composition.rechecking.drain().getOrElse(fail("recheck"))
            val rechecks = jobState.get().values.toVector.filter(_.kind == Job.Kind("acquire_recheck"))
            assert(rechecks.forall(job => Stage.same(one = job.stage, other = Stage.Done)), rechecks.toString)
            jobState
              .get()
              .values
              .toVector
              .filter(job => job.kind == Job.Kind("ingest") && Stage.same(one = job.stage, other = Stage.Queued))
              .foreach { job =>
                val stored = composition.ingestQueue.process(job.id).getOrElse(fail("conversion"))
                assert(Stage.same(one = stored.stage, other = Stage.Done), stored.toString)
              }
            val _ = compared(
              client,
              binding.port,
              name = "recheck again (nothing due)",
              method = "POST",
              path = "/api/queue/acquire/recheck",
              body = """{"dryRun":true}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "acquire list --all (with the checks)",
              method = "GET",
              path = "/api/queue/acquire?all=true"
            )
            val (exportStatus, exported) = sent(client, binding.port, "GET", "/api/queue/acquire/export", "")
            assertEquals(exportStatus, 200)
            assertEquals(exported.trim, blocks("acquire export").drop(4).trim)
            about(client, binding.port, block = "about: the re-check", key = "acquireRecheck")
            assertEquals(
              queueMarkdown(tool(client, binding.port, name = "acquire_list", arguments = """{"all":true}""")),
              queueMarkdown(blocks("mcp queue acquire"))
            )
            val _ =
              compared(
                client,
                binding.port,
                name = "candidates (none yet)",
                method = "GET",
                path = "/api/acquire/candidates?goal=zqa-goal"
              )
            val _ = compared(
              client,
              binding.port,
              name = "sweep --dry-run",
              method = "POST",
              path = "/api/acquire/candidates/sweep",
              body = """{"goal":"zqa-goal","dryRun":true}"""
            )
            assertEquals(candidates.dois(Worklist.Goal("zqa-goal")), Right(Set.empty))
            val _ = compared(
              client,
              binding.port,
              name = "sweep",
              method = "POST",
              path = "/api/acquire/candidates/sweep",
              body = """{"goal":"zqa-goal"}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "sweep (no such goal)",
              method = "POST",
              path = "/api/acquire/candidates/sweep",
              body = """{"goal":"zqa-absent"}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "candidates",
              method = "GET",
              path = "/api/acquire/candidates?goal=zqa-goal"
            )
            val _ = compared(
              client,
              binding.port,
              name = "candidates --limit 1 --offset 1",
              method = "GET",
              path = "/api/acquire/candidates?goal=zqa-goal&limit=1&offset=1"
            )
            val _ = compared(
              client,
              binding.port,
              name = "mark seen",
              method = "POST",
              path = "/api/acquire/candidates/mark",
              body = """{"ids":[1],"state":"seen"}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "mark (bad state)",
              method = "POST",
              path = "/api/acquire/candidates/mark",
              body = """{"ids":[1],"state":"wrong"}"""
            )
            val _ = compared(
              client,
              binding.port,
              name = "candidates --state seen",
              method = "GET",
              path = "/api/acquire/candidates?state=seen"
            )
            val _ =
              compared(
                client,
                binding.port,
                name = "candidates --state wrong",
                method = "GET",
                path = "/api/acquire/candidates?state=wrong"
              )
            val _ = compared(
              client,
              binding.port,
              name = "sweep again (CORE's budget spent)",
              method = "POST",
              path = "/api/acquire/candidates/sweep",
              body = """{"goal":"zqa-goal"}"""
            )
            about(client, binding.port, block = "about: the upstream quotas", key = "upstreams")
            val watches = candidates.watches(Worklist.Goal("zqa-goal")).getOrElse(fail("watches"))
            assertEquals(watches.size, 6)
            assert(watches.filterNot(_.key.index == Candidate.Index("core")).forall(_.watermark.isDefined))
            assert(
              watches
                .filter(_.key.index == Candidate.Index("core"))
                .forall(watch => watch.watermark.isEmpty && watch.lastError.isDefined)
            )
            assertEquals(fixture.unauthorised.get(), 0)
            assertEquals(fixture.requests.get().count(_.contains("api.core.ac.uk")), 0)
            assertEquals(
              markdown(tool(client, binding.port, name = "candidates", arguments = """{"goal":"zqa-goal"}""")),
              blocks("mcp candidates").trim
            )
            assertEquals(
              sweepMarkdown(
                tool(
                  client,
                  binding.port,
                  name = "candidates_sweep",
                  arguments = """{"body":{"goal":"zqa-goal","dryRun":true}}"""
                )
              ),
              sweepMarkdown(
                blocks("mcp candidates sweep dry").split("\n  >", 2).headOption.getOrElse(fail("sweep Markdown"))
              )
            )
            assertEquals(
              tool(
                client,
                binding.port,
                name = "candidates_mark",
                arguments = """{"body":{"ids":[3],"state":"dismissed"}}"""
              ),
              blocks("mcp candidates mark").trim
            )
            val why = tool(client, binding.port, name = "acquire_why", arguments = """{"id":6}""")
            assertEquals(
              tool(client, binding.port, name = "candidates_sweep", arguments = """{"body":{}}"""),
              blocks("mcp candidates sweep (no goal)").trim.stripPrefix("_").stripSuffix("_")
            )
            assert(why.contains("Acquisition #6"))
            assert(why.contains("no copy"))
          finally client.close()
        }
      }
    }
