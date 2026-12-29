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
import util.data.exchange.Carried
import util.database.SharedState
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

import java.time.{Clock, Duration}
import java.util.Random

import scala.concurrent.duration.FiniteDuration
import scala.io.Source

final class AcquireWorkflowSuite extends FunSuite:
  import AcquireWorkflowSuite.Verb

  override val munitTimeout: FiniteDuration = FiniteDuration(3, "min")

  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))
  private def text(json: Json, name: String): Option[String] = field(json, name).flatMap(_.asString)
  private def number(json: Json, name: String): Option[Int] = field(json, name).flatMap(_.asNumber).flatMap(_.toInt)
  private def listed(json: Json, name: String): Vector[Json] = field(json, name).flatMap(_.asArray).toVector.flatten

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String): (Int, String) =
    val response = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .contentType("application/json")
      .body(body)
      .send(client)
    response.code.code -> response.body.merge

  private def answered(
      client: SyncBackend,
      port: Int,
      status: Int,
      method: String,
      path: String,
      body: String = ""
  ): Json =
    val (code, answer) = sent(client, port, method, path, body)
    assertEquals(code, status, s"$method $path: $answer")
    val parsed = readFromString[Json](answer)
    if status != 200 then assert(listed(parsed, "problems").nonEmpty, answer)
    parsed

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

  test("acquire items are checked for legal copies and candidates are swept, paged and marked within the budgets"):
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
          def word(verb: Verb): String = verb match
            case Verb.Get    => "GET"
            case Verb.Post   => "POST"
            case Verb.Patch  => "PATCH"
            case Verb.Delete => "DELETE"
          def call(status: Int, verb: Verb, path: String)(body: String): Json =
            answered(client, port = binding.port, status = status, method = word(verb), path = path, body = body)
          def fetch(status: Int, verb: Verb, path: String): Json =
            answered(client, port = binding.port, status = status, method = word(verb), path = path)
          try
            val added = Vector(
              "Get 10.5555/zq.open2" -> None,
              "Have we 10.5555/zq.open?" -> None,
              "Get 10.5555/zq.ref1" -> None,
              "Wanted: doi:10.5555/zq.closed" -> Some("zq"),
              "Remove me (zq)" -> None,
              "A Zq atlas (buy)" -> None
            ).map { (asked, topic) =>
              val topical = topic.fold("")(value => s""","topic":"$value"""")
              val item = call(200, Verb.Post, "/api/queue/acquire")(s"""{"text":"$asked"$topical}""")
              assertEquals(text(item, "status"), Some("open"))
              assertEquals(text(item, "text"), Some(asked))
              assertEquals(text(item, "topic"), topic)
              assertEquals(text(item, "list"), Some("acquire"))
              assertEquals(text(item, "actor"), Some("person"))
              assertEquals(text(item, "doneAt"), None)
              assertEquals(text(item, "reason"), None)
              val made = field(item, "creator").getOrElse(fail(asked))
              assertEquals((text(made, "kind"), text(made, "surface")), (Some("manual"), Some("rest")))
              asked -> number(item, "id").getOrElse(fail(asked))
            }.toMap
            assertEquals(added.values.toVector.sorted, Vector(3, 4, 5, 6, 7, 8))
            val _ = call(400, Verb.Post, "/api/queue/acquire")("""{"text":" "}""")
            val closed = call(200, Verb.Patch, "/api/queue/items/8")("""{"status":"done","reason":"bought"}""")
            assertEquals(text(closed, "status"), Some("done"))
            assertEquals(text(closed, "reason"), Some("bought"))
            assertEquals(text(closed, "text"), Some("A Zq atlas (buy)"))
            assert(text(closed, "doneAt").isDefined, closed)
            val removed = fetch(200, Verb.Delete, "/api/queue/items/7")
            assertEquals((number(removed, "id"), text(removed, "text")), (Some(7), Some("Remove me (zq)")))
            val _ = fetch(404, Verb.Delete, "/api/queue/items/7")
            def open(listing: Json): Vector[Int] =
              listed(listing, "items").filter(text(_, "status").contains("open")).flatMap(number(_, "id"))
            def ids(listing: Json): Vector[Int] = listed(listing, "items").flatMap(number(_, "id"))
            val before = fetch(200, Verb.Get, "/api/queue/acquire")
            assertEquals(ids(before).sorted, Vector(1, 3, 4, 5, 6))
            val dry = call(200, Verb.Post, "/api/queue/acquire/recheck")("""{"dryRun":true}""")
            assertEquals((field(dry, "dryRun").flatMap(_.asBoolean), number(dry, "due")), (Some(true), Some(3)))
            val one = call(200, Verb.Post, "/api/queue/acquire/recheck")("""{"dryRun":true,"id":6}""")
            assertEquals(number(one, "due"), Some(1))
            assertEquals(ids(fetch(200, Verb.Get, "/api/queue/acquire")), ids(before))
            val all = call(200, Verb.Post, "/api/queue/acquire/recheck")("""{"all":true}""")
            assertEquals((field(all, "dryRun").flatMap(_.asBoolean), number(all, "due")), (Some(false), Some(4)))
            val _ = composition.rechecking.drain().getOrElse(fail("recheck"))
            val rechecks = jobState.get().values.toVector.filter(_.kind == Job.Kind("acquire_recheck"))
            assert(rechecks.nonEmpty)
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
            assertEquals(
              number(call(200, Verb.Post, "/api/queue/acquire/recheck")("""{"dryRun":true}"""), "due"),
              Some(0)
            )
            val checked = fetch(200, Verb.Get, "/api/queue/acquire?all=true")
            val outcomes =
              listed(checked, "checks").flatMap(check => number(check, "item").zip(text(check, "outcome"))).toMap
            assertEquals(outcomes.get(added("Get 10.5555/zq.open2")), Some("fetched"))
            assertEquals(outcomes.get(added("Have we 10.5555/zq.open?")), Some("closed"))
            assertEquals(outcomes.get(added("Get 10.5555/zq.ref1")), Some("no-copy"))
            assertEquals(outcomes.get(added("Wanted: doi:10.5555/zq.closed")), Some("no-copy"))
            assertEquals(open(checked).sorted, Vector(1, 5, 6))
            assert(!ids(checked).contains(7), "a removed item stays removed")
            val newest = fetch(200, Verb.Get, "/api/queue/acquire?all=true&limit=2")
            val newestIds = ids(checked).sorted.takeRight(2)
            assertEquals(ids(newest), newestIds)
            val older = number(newest, "older")
            assertEquals(older, newestIds.headOption)
            val rest = fetch(200, Verb.Get, s"/api/queue/acquire?all=true&limit=50&before=${older.getOrElse(0)}")
            assertEquals(ids(rest) ++ ids(newest), ids(checked).sorted)
            assertEquals(number(rest, "older"), None)
            val (exportStatus, exported) = sent(client, binding.port, "GET", "/api/queue/acquire/export", "")
            assertEquals(exportStatus, 200)
            assert(exported.contains("Find the Zq ledger (no DOI)"), exported)
            val about = fetch(200, Verb.Get, "/api/about")
            assert(field(about, "acquireRecheck").nonEmpty, "the About page reports the re-check")
            assert(field(about, "upstreams").nonEmpty, "the About page reports the upstream quotas")
            val queued = tool(client, binding.port, name = "acquire_list", arguments = """{"all":true}""")
            assert(queued.contains("Wanted: doi:10.5555/zq.closed"), queued)
            def candidateIds(listing: Json): Vector[Int] = listed(listing, "candidates").flatMap(number(_, "id"))
            assertEquals(candidateIds(fetch(200, Verb.Get, "/api/acquire/candidates?goal=zqa-goal")), Vector.empty)
            val dryRun =
              call(200, Verb.Post, "/api/acquire/candidates/sweep")("""{"goal":"zqa-goal","dryRun":true}""")
            assertEquals(
              (number(dryRun, "found"), number(dryRun, "added"), field(dryRun, "dryRun").flatMap(_.asBoolean)),
              (Some(8), Some(3), Some(true))
            )
            assertEquals(candidates.dois(Worklist.Goal("zqa-goal")), Right(Set.empty))
            val swept = call(200, Verb.Post, "/api/acquire/candidates/sweep")("""{"goal":"zqa-goal"}""")
            assertEquals(
              (number(swept, "found"), number(swept, "added"), number(swept, "unseen")),
              (Some(8), Some(3), Some(3))
            )
            assertEquals(
              field(swept, "skipped").flatMap(field(_, "in the corpus or queued")).flatMap(_.asNumber).flatMap(_.toInt),
              Some(4)
            )
            val _ = call(404, Verb.Post, "/api/acquire/candidates/sweep")("""{"goal":"zqa-absent"}""")
            val stored = fetch(200, Verb.Get, "/api/acquire/candidates?goal=zqa-goal")
            assertEquals(candidateIds(stored).size, 3)
            assert(listed(stored, "candidates").forall(text(_, "state").contains("new")))
            assertEquals(
              candidateIds(fetch(200, Verb.Get, "/api/acquire/candidates?goal=zqa-goal&limit=1&offset=1")),
              candidateIds(stored).slice(1, 2)
            )
            val marked = call(200, Verb.Post, "/api/acquire/candidates/mark")("""{"ids":[1],"state":"seen"}""")
            assertEquals((text(marked, "state"), number(marked, "updated")), (Some("seen"), Some(1)))
            val _ = call(400, Verb.Post, "/api/acquire/candidates/mark")("""{"ids":[1],"state":"wrong"}""")
            assertEquals(candidateIds(fetch(200, Verb.Get, "/api/acquire/candidates?state=seen")), Vector(1))
            val _ = fetch(400, Verb.Get, "/api/acquire/candidates?state=wrong")
            val again = call(200, Verb.Post, "/api/acquire/candidates/sweep")("""{"goal":"zqa-goal"}""")
            assertEquals((number(again, "added"), number(again, "again")), (Some(0), Some(3)))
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
            val listedByTool = tool(client, binding.port, name = "candidates", arguments = """{"goal":"zqa-goal"}""")
            assert(listedByTool.contains("10.5555/zq.fresh2"), listedByTool)
            assert(!listedByTool.contains("10.5555/zq.fresh1"), "a seen candidate is not new: " + listedByTool)
            val sweptByTool = tool(
              client,
              binding.port,
              name = "candidates_sweep",
              arguments = """{"body":{"goal":"zqa-goal","dryRun":true}}"""
            )
            assert(sweptByTool.contains("zqa-goal"), sweptByTool)
            val dismissed = tool(
              client,
              binding.port,
              name = "candidates_mark",
              arguments = """{"body":{"ids":[3],"state":"dismissed"}}"""
            )
            assert(dismissed.contains("1"), dismissed)
            assertEquals(candidateIds(fetch(200, Verb.Get, "/api/acquire/candidates?state=dismissed")), Vector(3))
            val why = tool(client, binding.port, name = "acquire_why", arguments = """{"id":6}""")
            assert(why.contains("Acquisition #6"), why)
            assert(why.contains("no copy"), why)
            val refused = tool(client, binding.port, name = "candidates_sweep", arguments = """{"body":{}}""")
            assert(refused.contains("goal"), refused)
          finally client.close()
        }
      }
    }

object AcquireWorkflowSuite:
  enum Verb derives CanEqual:
    case Get, Post, Patch, Delete
