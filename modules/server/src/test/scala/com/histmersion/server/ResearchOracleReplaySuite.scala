package com.histmersion
package server

import api.research.articles.{Audit as WireAudit, Slug as WireSlug}
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.subjects.{PostgresSubjectRepository, SubjectService}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.places.{PlaceScopeService, PostgresPlaceScopeRepository}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.checks.{CheckService, PostgresCheckRepository}
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.formatting.MarkdownParser
import domain.library.search.{PostgresSearchRepository, SearchService}
import domain.library.sources.{AutomationSourceReferrer, PostgresSourceRepository, Source, SourceService}
import domain.research.articles.{
  Article,
  ArticlesControllers,
  ArticleService,
  AuditControllers,
  AuditService,
  CritiqueControllers,
  CritiqueService,
  FormattingControllers,
  FormattingService,
  PostgresArticleRepository,
  PutControllers,
  ResearchReferrer,
  ReviewControllers,
  Slug,
  WritingService
}
import domain.research.articles.review.{LedgerService, PostgresLedgerRepository, ReviewService}
import kernel.boundary.text.Show.shown
import server.views.{ArticleFormatWording, ArticleMentioning, ArticleTitles, PageCapture}
import util.data.exchange.Carried
import util.database.{Database, Instance, TestDatabase}
import util.identity.Ids
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

import java.sql.{Connection, DriverManager}
import java.time.Instant
import java.util.Random

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.duration.Duration
import scala.util.Try

final class ResearchOracleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(10, "min")

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def checkedCaptures: Vector[ResearchOracle.Capture] =
    assert(
      ResearchOracle.available("captures.jsonl"),
      "R0 notYet: pinned-master checkpoints are missing; run scripts/dev/library-oracle-fixture.sh 55473 research"
    )
    ResearchOracle.captures

  private def tables(captures: Vector[ResearchOracle.Capture]): Vector[String] = ResearchOracle.tables(captures)

  private def restore(connection: Connection, capture: ResearchOracle.Capture, tables: Vector[String]): Unit =
    ResearchOracle.restore(connection, capture, tables)

  final private case class Reads(
      articles: ArticleService,
      sources: SourceService,
      citations: CitationService,
      reviews: ReviewService
  ):
    def critiques: CritiqueControllers =
      CritiqueControllers(articles, CritiqueService(CritiqueService.Site(articles, sources, citations)))
    def audits: AuditControllers =
      AuditControllers(
        AuditService(
          AuditService.Site(
            articles = articles,
            sources = sources,
            citations = citations,
            parser = MarkdownParser.tables,
            least = Article.Summary.Chars(80),
            clock = TestComposition.clock
          )
        ),
        ArticleFormatWording()
      )
    def formatting: FormattingControllers =
      FormattingControllers(
        articles,
        FormattingService(FormattingService.Site(articles, sources, MarkdownParser.tables, TestComposition.clock)),
        ArticleFormatWording()
      )
    def writing: WritingService =
      WritingService(
        WritingService.Site(
          articles = articles,
          sources = sources,
          citations = citations,
          formatting = FormattingService(
            FormattingService.Site(articles, sources, MarkdownParser.tables, TestComposition.clock)
          ),
          reasons = Article.Rationale.Chars(500),
          ids = Ids(TestComposition.clock, Random(59)),
          origin = TestComposition.origin,
          clock = TestComposition.clock
        )
      )

  private def reads(database: Database): Reads =
    val library = LibraryOracleServer.settings
    val articles = ArticleService(database.transactor, PostgresArticleRepository())
    val sources = SourceService(
      transactor = database.transactor,
      repository = PostgresSourceRepository(),
      site = SourceService.Site(
        clock = TestComposition.clock,
        passages = library.limits,
        fullText = library.fullTextChars,
        chunk = library.chunkChars,
        mentions = ArticleMentioning(articles),
        ids = Ids(TestComposition.clock, Random(7)),
        origin = TestComposition.origin
      ),
      referrers = Source.Referrer.Registry(
        Vector(
          ResearchReferrer(PostgresArticleRepository(), TestComposition.clock),
          AutomationSourceReferrer(
            GoalService.References(PostgresGoalRepository()),
            QueueService.Worklog(
              PostgresQueueRepository(),
              Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(11)), TestComposition.origin)
            ),
            TestComposition.clock
          )
        )
      )
    )
    val citations = CitationService(
      transactor = database.transactor,
      repository = PostgresEdgeRepository(),
      site = CitationService.Site(
        sources = sources,
        articles = ArticleTitles(articles),
        depth = library.graph.depth,
        deepest = library.graph.maxDepth
      )
    )
    val reviews = ReviewService(
      ReviewService.Site(
        articles = articles,
        ledgers = LedgerService(database.transactor, PostgresLedgerRepository()),
        automation = SubjectService(database.transactor, PostgresSubjectRepository())
      )
    )
    Reads(articles = articles, sources = sources, citations = citations, reviews = reviews)

  private def withReads[A](suite: String)(run: (Connection, Reads) -> A): A =
    TestDatabase.scratch(s"research_r4_$suite") { settings =>
      TestDatabase.opened(settings, Instance.Holder("research-oracle-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try run(connection, reads(database))
        finally connection.close()
      }
    }

  private def withServer[A](suite: String)(run: (Connection, Int, SyncBackend) -> A): A =
    withServing(suite)((connection, port, backend, _) => run(connection, port, backend))

  private def withServing[A](suite: String)(run: (Connection, Int, SyncBackend, Reads) -> A): A =
    TestDatabase.scratch(s"research_r0_$suite") { settings =>
      TestDatabase.opened(settings, Instance.Holder("research-oracle-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val library = LibraryOracleServer.settings
        val built = reads(database)
        val articles = built.articles
        val sources = built.sources
        val composition = TestComposition(
          "histmersion { server { port = 8000 } }",
          Vector(loopback),
          TestComposition.owner,
          articles = articles,
          ledgers = LedgerService(database.transactor, PostgresLedgerRepository()),
          subjects = SubjectService(database.transactor, PostgresSubjectRepository())
        ).serving(
          sources = sources,
          findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
          citations = built.citations,
          storedSourceChecks = Some(
            CheckService(
              transactor = database.transactor,
              repository = PostgresCheckRepository(),
              site = CheckService.Site(
                sources = sources,
                suggestions = LibraryOracleServer.checks.suggestions,
                budget = library.reindexChars,
                parser = MarkdownParser.tables
              )
            )
          ),
          sourceArticles = ArticleTitles(articles),
          search = SearchService(
            transactor = database.transactor,
            repository = PostgresSearchRepository(),
            site = SearchService.Site(
              places = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
              snippet = library.searching.snippet.words
            )
          )
        )
        val options = composition.options
        val served = composition.served.toList
        Scope.supervised {
          val binding = summon[Scope].lending(
            NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start()
          )
          val backend = DefaultSyncBackend()
          val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
          try run(connection, binding.port, backend, built)
          finally
            connection.close()
            backend.close()
        }
      }
    }

  private def request(
      client: SyncBackend,
      port: Int,
      method: String,
      path: String,
      body: String
  ): (Int, String, String) =
    val target = Uri.unsafeParse(s"http://127.0.0.1:$port$path")
    val response = method match
      case "GET"  => basicRequest.get(target).followRedirects(false).send(client)
      case "POST" =>
        basicRequest
          .post(target)
          .header("Content-Type", "application/json")
          .header("Accept", "application/json, text/event-stream")
          .body(body)
          .send(client)
      case "PUT" if path.startsWith("/api/articles/") || path.startsWith("/api/sources/") =>
        basicRequest.put(target).header("Content-Type", "application/json").body(body).send(client)
      case "PATCH" if path.startsWith("/api/articles/") =>
        basicRequest.patch(target).header("Content-Type", "application/json").body(body).send(client)
      case "DELETE" if path.startsWith("/api/articles/") => basicRequest.delete(target).send(client)
      case other => fail(s"R0 never replays a fixture-producing write: $other $path")
    (response.code.code, response.body.fold(identity, identity), response.header("Location").getOrElse("-"))

  private def json(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private def ruled(words: Vector[String]): String = words.map(word => s"rule=$word").mkString("?", "&", "")

  private def reported(client: SyncBackend, port: Int, words: Vector[String]): Vector[Json] =
    val (status, body, _) =
      request(client = client, port = port, method = "GET", path = s"/api/lint${ruled(words)}", body = "")
    assertEquals(status, 200, body)
    field(json(body), "rules").asArray.toVector.flatten

  private def linted(client: SyncBackend, port: Int, word: String): (Int, String, String) =
    request(client = client, port = port, method = "GET", path = s"/api/lint${ruled(Vector(word))}", body = "")

  private def asked(capture: ResearchOracle.Capture): String = ResearchOracle.asked(capture)

  private def refusal(entry: ResearchOracle.Entry): Boolean =
    entry.block.body.take(3).toIntOption.exists(_ >= 400) || toolRefusal(entry)

  private def masterProblem: Set[String] = Set("case", "data", "group", "text")
  private def nextProblem: Set[String] = Set("case", "group", "text")

  private def sentenced(json: Json, shape: Set[String]): Json = json match
    case Json.Obj(fields) if fields.fields.map(_._1).toSet == shape =>
      Json.Obj(JsonObject(fields.fields.filter(_._1 == "text")))
    case Json.Obj(fields) => Json.Obj(JsonObject(fields.fields.map((key, value) => key -> sentenced(value, shape))))
    case Json.Arr(values) => Json.Arr(values.map(sentenced(_, shape)))
    case other            => other

  private def shaped(json: Json): Boolean = json match
    case Json.Obj(fields) =>
      fields.fields.map(_._1).toSet == masterProblem || fields.fields.exists((_, value) => shaped(value))
    case Json.Arr(values) => values.exists(shaped)
    case _                => false

  private def problemShaped(entry: ResearchOracle.Entry): Boolean =
    entry.block.body.startsWith("200 ") &&
      Try(readFromString(entry.block.body.drop(4))(using JsonCodec.jsonValueCodec)).toOption.exists(shaped)

  private def bySentence(answer: String, shape: Set[String]): String =
    val (status, body) = answer.splitAt(4)
    status + OracleAnswer.laidOut(
      OracleAnswer.sorted(sentenced(readFromString(body)(using JsonCodec.jsonValueCodec), shape))
    )

  private def toolRefusal(entry: ResearchOracle.Entry): Boolean =
    val text = entry.block.body.trim
    entry.path == "/mcp" && (
      text.length > 2 && text.startsWith("_") && text.endsWith("_") ||
        entry.block.file == "articles" && Set(
          "== tool get_article unknown",
          "== tool put_article refused (an unknown key)"
        ).contains(entry.block.heading)
    )

  private def toolError(body: String): Option[String] =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    val result = readFromString(payload)(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
    Option
      .when(result.flatMap(_("isError")).flatMap(_.asBoolean).contains(true))(toolText(body))
      .filter(_.trim.nonEmpty)

  private def toolText(body: String): String = ResearchOracle.toolText(body)

  test("R0 accounts for every step, bundle section and row assertion without splitting Markdown answers"):
    val ledger = ResearchOracle.ledger
    assertEquals(ledger.map(_.block), ResearchOracle.files.flatMap(ResearchOracle.blocks))
    assertEquals(ledger.map(entry => (entry.block.file, entry.block.line)).distinct.size, ledger.size)
    assertEquals(
      ResearchOracle.files.map(file => file -> ledger.count(_.block.file == file)).toMap,
      Map("articles" -> 179, "lint" -> 42, "exchange" -> 127, "links" -> 79)
    )
    assertEquals(ledger.count(_.kind == "rows"), 110)
    assert(ledger.filter(_.block.heading.startsWith("== entities/")).forall(_.owner == "M8"))
    assertEquals(ledger.count(_.block.heading.startsWith("== the mirror's note")), 5)

  test("R0 keeps all four master answer files byte-identical to the pinned answers"):
    ResearchOracle.resource("answers.sha256").linesIterator.foreach { line =>
      line.split("  ", 2).toVector match
        case Vector(expected, file) =>
          assertEquals(ResearchOracle.digest(ResearchOracle.resource(file)), expected, file)
        case _ => fail(s"bad answer digest $line")
    }

  private def corpusChecked(entry: ResearchOracle.Entry): Boolean =
    entry.block.file == "lint" && entry.owner == "R13"

  private def noteImportChecked(entry: ResearchOracle.Entry): Boolean =
    entry.block.file == "articles" && entry.owner == "R15a"

  private def scenarioRowsChecked(entry: ResearchOracle.Entry): Boolean =
    entry.block.file == "articles" && entry.owner == "R9a+R9b+R9c"

  private def sourceSetupChecked(entry: ResearchOracle.Entry): Boolean =
    entry.kind == "step" && entry.owner.startsWith("M4-") && entry.method.isEmpty

  private def branchMarkerChecked(entry: ResearchOracle.Entry): Boolean =
    entry.kind == "section" && entry.owner.startsWith("R") &&
      Set("exchange", "links").contains(entry.block.file) && entry.block.body.trim.isEmpty

  private def putChecked(entry: ResearchOracle.Entry): Boolean =
    entry.owner == "R6" && entry.kind == "step" &&
      !entry.block.body.take(3).toIntOption.exists(_ >= 400) &&
      !(entry.block.heading.startsWith("== tool") && entry.block.body.startsWith("200 {"))

  ResearchOracle.ledger.foreach { entry =>
    test(s"${entry.status} ${entry.owner}: ${entry.block.file}:${entry.block.line} ${entry.block.heading}"):
      assert(entry.owner.nonEmpty)
      assert(entry.prerequisites.nonEmpty)
      assert(entry.checkpoint.nonEmpty)
      entry.status match
        case "notYet" => assert(entry.owner.nonEmpty)
        case "same"   =>
          assert(
            entry.method.nonEmpty || corpusChecked(entry) || noteImportChecked(entry) || scenarioRowsChecked(
              entry
            ) || branchMarkerChecked(entry) || sourceSetupChecked(entry) || ResearchOracle.creditedByM8(entry),
            "a fixture never proves its prerequisite write"
          )
        case "intended" =>
          assert(
            entry.method.nonEmpty || noteImportChecked(entry) || putChecked(entry),
            "a fixture never proves its prerequisite write"
          )
          assert(
            refusal(entry) || problemShaped(entry) || entry.owner == "R16" || putChecked(entry),
            s"${entry.block.heading}: a recorded migration.md §6 decision must cover the difference"
          )
        case other => fail(s"R0 has no owner-decided migration difference for $other")
  }

  test("R0 pinned-master captures retain distinct pre/post-rename, branch and populated-review checkpoints"):
    val captures = checkedCaptures
    captures.foreach { capture =>
      assertEquals(ResearchOracle.digest(ResearchOracle.resource(capture.fixture)), capture.sha256, capture.fixture)
    }
    val before = captures
      .find(c => c.database == "art" && c.step == "rows before the renames")
      .getOrElse(fail("no pre-rename rows"))
    val after = captures
      .find(c => c.database == "art" && c.step == "rows after the renames and deletes")
      .getOrElse(fail("no post-rename rows"))
    assert(before.sha256 != after.sha256)
    assert(captures.exists(c => c.database == "review" && c.step == "populated review"))
    withServer("branches") { (connection, _, _) =>
      val selected = tables(captures)
      Vector("xlib", "xhome", "xcopy", "xinc", "llib", "lhome").foreach { branch =>
        val capture = captures
          .find(c => c.database == branch && c.method == "ROWS")
          .getOrElse(fail(s"missing independently generated branch $branch"))
        restore(connection, capture, selected)
      }
    }

  test("R0 captures the oracle's pre/post-rename history cardinality without claiming write equivalence"):
    val captures = checkedCaptures
    def count(capture: ResearchOracle.Capture, table: String): Int =
      ResearchOracle.resource(capture.fixture).linesIterator.count(_.startsWith(s"INSERT INTO public.$table ("))
    val before = captures
      .find(c => c.database == "art" && c.step == "rows before the renames")
      .getOrElse(fail("no pre-rename rows"))
    val after = captures
      .find(c => c.database == "art" && c.step == "rows after the renames and deletes")
      .getOrElse(fail("no post-rename rows"))
    assertEquals((count(before, "articles"), count(before, "article_versions")), (8, 19))
    assertEquals((count(after, "articles"), count(after, "article_versions")), (7, 26))
    assertEquals(count(after, "article_aliases"), 1)
    assertEquals(count(after, "article_critique_reasons"), 1)
    assertEquals(count(after, "sources"), 4)
    val lint = captures.find(c => c.database == "lint" && c.method == "ROWS").getOrElse(fail("no lint rows"))
    assertEquals(count(lint, "article_versions"), 0)

  test("R14 renders the five captured mirror notes from the restored home corpus through the export operation"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val notes = ResearchOracle.blocks("links").filter(_.heading.startsWith("== the mirror's note of "))
    assertEquals(notes.size, 5)
    withServer("r14_mirror_notes") { (connection, port, client) =>
      notes.foreach { note =>
        val slug = note.heading.stripPrefix("== the mirror's note of ")
        val path = s"/api/articles/$slug/export"
        val capture = captures
          .find(c => c.database == "lhome" && c.method == "GET" && c.path == path)
          .getOrElse(fail(s"no captured mirror note $slug"))
        restore(connection, capture, selected)
        val (status, body, _) = request(client, port, "GET", path, "")
        assertEquals(status, 200)
        assertNoDiff(s"200 $body", note.body, slug)
      }
    }

  test("R15a replays all four captured note imports and compares the resulting articles, links and history"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val imports = ResearchOracle.ledger.filter(_.owner == "R15a")
    assertEquals(imports.size, 4)
    withServer("r15a_imports") { (connection, port, client) =>
      imports.foreach { entry =>
        val index = captures.indexWhere(c => c.database == "art" && c.step == entry.block.heading.stripPrefix("== "))
        assert(index >= 0, entry.block.heading)
        val capture = captures(index)
        restore(connection, capture, selected)
        val before = researchRows(connection)
        val (status, body, _) = request(client, port, capture.method, capture.path, capture.body)
        val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
        if status == 400 then
          assertEquals(status.toString, entry.block.body.take(3))
          assert(body.contains("no YAML frontmatter in the note"), body)
          assertEquals(researchRows(connection), before)
        else
          assertNoDiff(names.of(status, body), entry.block.body)
          if capture.step.startsWith("import a note: stale") then assertEquals(researchRows(connection), before)
          val slug = if entry.block.heading.endsWith("a new article") then "zr_imported" else "zr_kings"
          val mine = writtenRows(connection, slug).take(1) ++ patchedRows(connection, slug).drop(1)
          val after = captures.drop(index + 1).find(_.database == "art").getOrElse(fail("no after state"))
          restore(connection, after, selected)
          assertEquals(
            mine,
            writtenRows(connection, slug).take(1) ++ patchedRows(connection, slug).drop(1),
            entry.block.heading
          )
      }
    }

  Vector("articles", "lint").foreach { file =>
    test(s"R0 $file read checkpoints run over HTTP against next; unavailable operations remain named notYet"):
      val captures = checkedCaptures
      val reads = ResearchOracle.ledger.filter(entry => entry.block.file == file && entry.method.nonEmpty)
      val selected = tables(captures)
      val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource(s"names-$file.tsv")))
      withServer(file) { (connection, port, client) =>
        reads.foreach { entry =>
          val capture =
            ResearchOracle.captured(entry, captures).getOrElse(fail(s"missing checkpoint ${entry.block.heading}"))
          restore(connection, capture, selected)
          val (status, body, location) = request(client, port, capture.method, capture.path, asked(capture))
          if entry.owner == "R14" && entry.status == "same" then
            val note = if capture.path == "/mcp" then toolText(body) else s"$status $body"
            assertNoDiff(note, entry.block.body, entry.block.heading)
          entry.status match
            case "notYet" => assert(status < 500, s"${entry.owner} ${entry.block.heading}: $status $body")
            case "same"   =>
              val actual = if capture.path == "/mcp" then answers.of(status, toolText(body)).stripPrefix(s"$status ")
              else if capture.path == "/articles" then s"$status $location"
              else answers.of(status, body)
              assertNoDiff(actual, entry.block.body)
            case "intended" if entry.owner == "R16" =>
              assertNoDiff(s"$status $body", PageCapture(entry.block.body).adapted, entry.block.heading)
            case "intended" if toolRefusal(entry) =>
              assertEquals(status, 200, entry.block.heading)
              assert(toolError(body).nonEmpty, s"${entry.block.heading}: no refusal in $body")
            case "intended" if problemShaped(entry) =>
              assertEquals(status, 200, entry.block.heading)
              assertNoDiff(
                bySentence(answers.of(status, body), nextProblem),
                bySentence(entry.block.body, masterProblem),
                entry.block.heading
              )
            case "intended" =>
              val expected = entry.block.heading match
                case "== patch zr_harbour: refused: a stale ifUpdatedAt"     => "409"
                case "== patch zr_harbour: refused: a malformed ifUpdatedAt" => "400"
                case _                                                       => entry.block.body.take(3)
              assertEquals(status.toString, expected, entry.block.heading)
              val error = readFromString(body)(using JsonCodec.jsonValueCodec).asObject
              assert(error.flatMap(_("outcome")).flatMap(_.asString).nonEmpty, s"${entry.block.heading}: $body")
              assert(error.flatMap(_("problems")).flatMap(_.asArray).exists(_.nonEmpty), entry.block.heading)
            case other => fail(s"no implemented replay policy for $other")
        }
      }
  }

  test("R3: zr_walls coverage over REST and MCP is master's whole, its free-text search counted on captured chunks"):
    val captures = checkedCaptures
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    def entry(heading: String): ResearchOracle.Entry =
      ResearchOracle.ledger
        .find(found => found.block.file == "articles" && found.block.heading == heading)
        .getOrElse(fail(s"no ledger entry $heading"))
    val walls = entry("== GET coverage of zr_walls")
    val tool = entry("== tool article_coverage")
    withServer("coverage") { (connection, port, client) =>
      val read = ResearchOracle.captured(walls, captures).getOrElse(fail("no walls checkpoint"))
      restore(connection, read, tables(captures))
      val (status, body, _) = request(client, port, read.method, read.path, read.body)
      assertNoDiff(answers.of(status, body), walls.block.body)
      val called = ResearchOracle.captured(tool, captures).getOrElse(fail("no tool checkpoint"))
      restore(connection, called, tables(captures))
      val (toolStatus, toolBody, _) = request(client, port, called.method, called.path, called.body)
      assertNoDiff(answers.of(toolStatus, toolText(toolBody)).stripPrefix(s"$toolStatus "), tool.block.body)
    }

  private def entry(file: String, heading: String): ResearchOracle.Entry =
    ResearchOracle.ledger
      .find(found => found.block.file == file && found.block.heading == heading)
      .getOrElse(fail(s"no ledger entry $file $heading"))

  private def answered(entry: ResearchOracle.Entry): Json =
    readFromString(entry.block.body.drop(4))(using JsonCodec.jsonValueCodec)

  private def field(json: Json, name: String): Json =
    json.asObject.flatMap(_(name)).getOrElse(fail(s"no $name in the answer"))

  private def fixing(client: SyncBackend, port: Int, words: Vector[String]): (Int, String) =
    val (status, body, _) =
      request(
        client = client,
        port = port,
        method = "POST",
        path = s"/api/lint/fix${if words.isEmpty then "" else ruled(words)}",
        body = ""
      )
    (status, body)

  private def laid(json: Json): String = OracleAnswer.laidOut(OracleAnswer.sorted(json))

  test("R13: research's six rules report, fix and report again as master's lint.txt, through the public lint"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-lint.tsv")))
    val rules = WireAudit.Rule.values.toVector
    val words = rules.map(rule => writeToString(rule).stripPrefix("\"").stripSuffix("\""))
    def research(answer: Json): Vector[String] =
      field(answer, "rules").asArray.toVector.flatten
        .filter(rule => field(rule, "rule").asString.exists(words.contains))
        .map(laid)
    def researchLines(answer: Json): Vector[String] =
      field(answer, "applied").asArray.toVector.flatten
        .flatMap(_.asString)
        .filter(line => words.exists(word => line.startsWith(s"$word:")))
    withServing("audits") { (connection, port, client, _) =>
      def fixed(word: String): String =
        val (status, body) = fixing(client, port, Vector(word))
        answers.of(status, body)
      def stored: Vector[Vector[String]] = researchRows(connection) ++ identityRows(connection) ++ Vector(
        lines(connection, "SELECT citekey::text FROM public.sources ORDER BY citekey COLLATE \"C\""),
        lines(connection, "SELECT ROW(alias, citekey)::text FROM public.source_aliases ORDER BY alias COLLATE \"C\"")
      )
      val rows = captures.find(c => c.database == "lint" && c.method == "ROWS").getOrElse(fail("no lint rows"))
      restore(connection, rows, selected)
      val master = stored
      val comparedTables = Vector(
        "articles",
        "article_versions",
        "article_links",
        "article_aliases",
        "article_critique_reasons",
        "tombstones",
        "alias_tombstones",
        "uid_aliases",
        "review_ledgers",
        "sources",
        "source_aliases"
      )
      assertEquals(comparedTables.size, master.size)
      val checkedRows = comparedTables.zip(master).map((table, rows) => s"## $table ${rows.size.toString} rows")
      val checkedSteps = words.flatMap(word => Vector(s"== lint $word", s"== lint fix $word", s"== lint $word after"))
      val owned = ResearchOracle.ledger.filter(corpusChecked)
      assert(owned.forall(_.status == "same"))
      assertEquals(owned.map(_.block.heading).toSet, (checkedSteps ++ checkedRows :+ "# the rows").toSet)
      val whole = entry(file = "lint", heading = "== lint")
      restore(connection, ResearchOracle.captured(whole, captures).getOrElse(fail("no lint checkpoint")), selected)
      assertEquals(stored, master, "master's rows did not change between the lint and its end")
      assertEquals(
        reported(client, port, words).map(laid),
        research(answered(whole)),
        "the aggregate lint's research rules"
      )
      assertEquals(
        field(answered(whole), "rules").asArray.toVector.flatten
          .flatMap(rule => field(rule, "rule").asString)
          .filter(words.contains),
        words,
        "master reports research's rules in this order"
      )
      words.foreach { word =>
        val (status, body, _) = linted(client, port, word)
        assertNoDiff(answers.of(status, body), entry(file = "lint", heading = s"== lint $word").block.body, word)
        assertNoDiff(fixed(word), entry(file = "lint", heading = s"== lint fix $word").block.body, word)
        assertEquals(stored, master, s"$word: the rows after its named fix")
        val (afterStatus, afterBody, _) = linted(client, port, word)
        assertNoDiff(
          answers.of(afterStatus, afterBody),
          entry(file = "lint", heading = s"== lint $word after").block.body,
          word
        )
      }
      val everySafe = answered(entry(file = "lint", heading = "== lint fix (every safe rule)"))
      val (everyStatus, everyBody) = fixing(client, port, Vector.empty)
      assertEquals(everyStatus, 200, everyBody)
      assertEquals(researchLines(json(everyBody)), researchLines(everySafe))
      assertEquals(researchLines(everySafe), Vector.empty)
      assertEquals(stored, master, "the rows after every safe fix")
      assertEquals(
        reported(client, port, words).map(laid),
        research(answered(entry(file = "lint", heading = "== lint after")))
      )
    }

  test("R6/R7: zr_walls' checklist before and after its critique-reasons patch is master's, filter or not"):
    val captures = checkedCaptures
    withReads("checklist") { (connection, reads) =>
      Vector(
        "== GET /api/articles/zr_walls" -> Vector("coverage", "critiques"),
        "== GET coverage of zr_walls" -> Vector("critiques")
      ).foreach { (heading, path) =>
        val step = entry(file = "articles", heading = heading)
        val critiques = path.foldLeft(answered(step))(field)
        restore(connection, ResearchOracle.captured(step, captures).getOrElse(fail(heading)), tables(captures))
        val found = reads.critiques.checklist(WireSlug("zr_walls")).getOrElse(fail("checklist"))
        val listed = Json.Arr(
          found.map(pair => readFromString(writeToString(pair))(using JsonCodec.jsonValueCodec))
        )
        assertNoDiff(
          OracleAnswer.laidOut(OracleAnswer.sorted(listed)),
          OracleAnswer.laidOut(OracleAnswer.sorted(critiques)),
          heading
        )
      }
    }

  private def lines(connection: Connection, query: String): Vector[String] =
    val statement = connection.createStatement()
    try
      val result = statement.executeQuery(query)
      Iterator.continually(result.next()).takeWhile(identity).map(_ => result.getString(1)).toVector
    finally statement.close()

  private def researchRows(connection: Connection): Vector[Vector[String]] =
    Vector(
      """SELECT ROW(slug, title, kind, body, summary, tags, regions, period, coverage_filter, coverage_reasons,
                    creator, uid, origin, created_at,
                    CASE WHEN slug = 'zr_messy' THEN NULL ELSE updated_at END)::text
         FROM public.articles ORDER BY slug COLLATE "C"""",
      """SELECT ROW(slug, body, summary, updated_at, creator, CASE WHEN slug = 'zr_messy' THEN NULL ELSE origin END)::text
         FROM public.article_versions
         ORDER BY slug COLLATE "C", updated_at, id""",
      """SELECT ROW(src_slug, target_kind, target)::text FROM public.article_links
         ORDER BY src_slug COLLATE "C", target_kind COLLATE "C", target COLLATE "C"""",
      """SELECT ROW(alias, slug)::text FROM public.article_aliases ORDER BY alias COLLATE "C"""",
      """SELECT ROW(slug, src, dst, reason, set_by)::text FROM public.article_critique_reasons
         ORDER BY slug COLLATE "C", src COLLATE "C", dst COLLATE "C""""
    ).map(lines(connection, _))

  private def scenarioQueries: Map[String, String] = Map(
    "articles" -> """SELECT row_to_json(r)::text FROM (SELECT body, coverage_reasons, kind, period::text,
      regions, slug, summary, tags, title, uid FROM public.articles) r ORDER BY slug COLLATE "C"""",
    "article_versions" -> """SELECT jsonb_build_object('body', body, 'slug', slug, 'summary', summary)::text
      FROM public.article_versions ORDER BY id""",
    "article_links" -> """SELECT row_to_json(r)::text FROM (SELECT src_slug, target, target_kind FROM public.article_links) r
      ORDER BY src_slug COLLATE "C", target_kind COLLATE "C", target COLLATE "C"""",
    "article_aliases" -> """SELECT row_to_json(r)::text FROM (SELECT alias, created_at, slug FROM public.article_aliases) r
      ORDER BY alias COLLATE "C"""",
    "article_critique_reasons" -> """SELECT row_to_json(r)::text FROM (SELECT dst, reason, set_by, slug, src
      FROM public.article_critique_reasons) r ORDER BY slug COLLATE "C", src COLLATE "C", dst COLLATE "C"""",
    "review_ledgers" -> "SELECT row_to_json(r)::text FROM public.review_ledgers r ORDER BY slug COLLATE \"C\"",
    "alias_tombstones" -> "SELECT row_to_json(r)::text FROM public.alias_tombstones r ORDER BY alias COLLATE \"C\"",
    "tombstones" -> """SELECT row_to_json(r)::text FROM (SELECT kind, uid FROM public.tombstones) r ORDER BY uid""",
    "uid_aliases" -> "SELECT row_to_json(r)::text FROM public.uid_aliases r ORDER BY alias_uid",
    "sources" -> """SELECT row_to_json(r)::text FROM (SELECT citekey FROM public.sources) r ORDER BY citekey COLLATE "C"""",
    "source_aliases" -> """SELECT row_to_json(r)::text FROM (SELECT alias, citekey FROM public.source_aliases) r
      ORDER BY alias COLLATE "C""""
  )

  test(
    "R17: the article scenario produces every final row section from its own writes without checkpoint substitutions"
  ):
    val captures = checkedCaptures
    val scenario = captures.filter(_.database == "art")
    assert(scenario.nonEmpty)
    assertEquals(
      scenario.filter(_.method == "ROWS").map(_.step),
      Vector("rows before the renames", "rows after the renames and deletes", "the rows")
    )
    val owned = ResearchOracle.ledger.filter(scenarioRowsChecked)
    assertEquals(owned.size, 36)
    assert(owned.forall(_.status == "same"))
    withServer("whole_article_scenario") { (connection, port, client) =>
      restore(connection, scenario.head, tables(captures))
      val gone = ArrayBuffer.empty[(String, String)]
      scenario.foreach { capture =>
        if capture.method == "ROWS" then
          val heading = if capture.step == "the rows" then "# the rows" else "== " + capture.step
          val section = ResearchOracle.ledger
            .dropWhile(entry => entry.block.file != "articles" || entry.block.heading != heading)
            .drop(1)
            .takeWhile(_.kind == "rows")
          assertEquals(section.size, 11)
          val identities =
            lines(connection, "SELECT uid::text || E'\\t' || slug FROM public.articles ORDER BY slug COLLATE \"C\"")
              .map(line =>
                line.split("\t", 2).toVector match
                  case Vector(uid, slug) => uid -> s"article:$slug"
                  case _                 => fail("article identity")
              )
          val names = OracleAnswer(identities.toMap ++ gone.map((uid, kind) => uid -> s"tombstone:$kind"))
          section.foreach { expected =>
            val table = expected.block.heading.stripPrefix("## ").takeWhile(_ != ' ')
            val query = scenarioQueries.getOrElse(table, fail(s"no projection for $table"))
            val actual = lines(connection, query).map(line => names.of(200, line).stripPrefix("200 ")).sorted
            val master = expected.block.body.linesIterator
              .filter(_.startsWith("{"))
              .map(line =>
                OracleAnswer.laidOut(OracleAnswer.sorted(readFromString(line)(using JsonCodec.jsonValueCodec)))
              )
              .toVector
              .sorted
            assertEquals(actual, master, s"$heading $table")
          }
          val tombstones = lines(connection, "SELECT uid::text || E'\\t' || kind FROM public.tombstones ORDER BY uid")
          assertEquals(tombstones.sorted, gone.map((uid, kind) => s"$uid\t$kind").toVector.sorted)
        else
          if capture.step == "delete the citing article" then
            bound(connection, query = "SELECT uid::text FROM public.articles WHERE slug = ?", slug = "zr_lost")
              .foreach(uid => gone += ((uid, "article")))
          if capture.step == "delete eps" then
            bound(connection, query = "SELECT uid::text FROM public.sources WHERE citekey = ?", slug = "zreps1999_lost")
              .foreach(uid => gone += ((uid, "source")))
          val original = asked(capture)
          val body =
            if capture.step == "patch zr_harbour: with the current ifUpdatedAt" ||
              capture.step == "import a note: stale (an mtime older than the row)"
            then
              val slug = if capture.step.startsWith("patch") then "zr_harbour" else "zr_walls"
              val (status, current, _) = request(client, port, "GET", s"/api/articles/$slug?brief=true", "")
              assertEquals(status, 200)
              val updated =
                field(field(readFromString(current)(using JsonCodec.jsonValueCodec), "article"), "updatedAt")
              val value = if capture.step.startsWith("patch") then updated
              else
                readFromString(
                  (Instant.parse(updated.asString.getOrElse(fail("updatedAt"))).toEpochMilli - 1L).toString
                )(using JsonCodec.jsonValueCodec)
              val key = if capture.step.startsWith("patch") then "ifUpdatedAt" else "mtime"
              val json =
                readFromString(original)(using JsonCodec.jsonValueCodec).asObject.getOrElse(fail("request object"))
              writeToString(
                Json.Obj(JsonObject(json.fields.map((name, kept) => name -> (if name == key then value else kept))))
              )(using JsonCodec.jsonValueCodec)
            else original
          val (status, response, _) = request(client, port, capture.method, capture.path, body)
          assert(status < 500, s"${capture.step}: $status $response")
      }
    }

  test("R12: next's own repair of zr_messy, on master's state before it, leaves master's research rows after it"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    val fixing = entry(file = "articles", heading = "== lint/fix messy")
    val after = entry(file = "articles", heading = "== lint messy after")
    withServer("repair") { (connection, port, client) =>
      restore(connection, ResearchOracle.captured(after, captures).getOrElse(fail("no after checkpoint")), selected)
      val master = researchRows(connection)
      val creator = "SELECT creator::text FROM public.article_versions WHERE slug = 'zr_messy'"
      assertEquals(lines(connection, creator), Vector("""{"kind": "unattributed", "surface": "rest"}"""))
      restore(connection, ResearchOracle.captured(fixing, captures).getOrElse(fail("no fix checkpoint")), selected)
      val unrepaired = researchRows(connection)
      val (status, body, _) = request(client, port, "POST", "/api/articles/zr_messy/lint/fix", "")
      assertNoDiff(answers.of(status, body), fixing.block.body)
      assertEquals(researchRows(connection), master)
      assertNotEquals(unrepaired, master)
      assertEquals(lines(connection, creator), Vector("""{"kind": "unattributed", "surface": "rest"}"""))
      assertEquals(
        lines(
          connection,
          """SELECT (origin = (SELECT id FROM public.instance LIMIT 1))::text FROM public.article_versions
             WHERE slug = 'zr_messy'"""
        ),
        Vector("true")
      )
      val (afterStatus, afterBody, _) = request(client, port, "GET", "/api/articles/zr_messy/lint", "")
      assertNoDiff(answers.of(afterStatus, afterBody), after.block.body)
      val (againStatus, againBody, _) = request(client, port, "POST", "/api/articles/zr_messy/lint/fix", "")
      assertNoDiff(answers.of(againStatus, againBody), after.block.body)
      assertEquals(researchRows(connection), master)
    }

  private def family(file: String, database: String): Boolean = file match
    case "articles" => database == "art"
    case "lint"     => database == "lint"
    case "exchange" => database.startsWith("x")
    case "links"    => database.startsWith("l") && database != "lint"
    case other      => fail(s"no research scenario $other")

  private def bound(connection: Connection, query: String, slug: String): Vector[String] =
    val statement = connection.prepareStatement(query)
    try
      statement.setString(1, slug)
      val result = statement.executeQuery()
      Iterator.continually(result.next()).takeWhile(identity).map(_ => result.getString(1)).toVector
    finally statement.close()

  private def writtenRows(connection: Connection, slug: String): Vector[Vector[String]] =
    Vector(
      bound(
        connection,
        query =
          """SELECT ROW(slug, title, kind, body, summary, tags, regions, period, coverage_filter, coverage_reasons,
                      creator, CASE WHEN slug = ? THEN NULL ELSE ROW(uid, origin, created_at, updated_at) END)::text
           FROM public.articles ORDER BY slug COLLATE "C"""",
        slug = slug
      ),
      lines(
        connection,
        """SELECT ROW(slug, body, summary, updated_at, creator, created_at, uid, origin)::text
           FROM public.article_versions ORDER BY slug COLLATE "C", updated_at, id"""
      )
    ) ++ researchRows(connection).drop(2)

  private def sortedAnswer(answer: String): String =
    val (status, body) = answer.splitAt(4)
    status + OracleAnswer.laidOut(OracleAnswer.sorted(readFromString(body)(using JsonCodec.jsonValueCodec)))

  test("R6: next's puts preserve named identities, master's attribution and whole answers"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val puts = ResearchOracle.ledger.filter(entry => entry.owner == "R6" && entry.kind == "step")
    assertEquals(puts.size, 28)
    withServer("puts") { (connection, port, client) =>
      val replayed = puts.flatMap { entry =>
        val heading = entry.block.heading.stripPrefix("== ")
        captures.zipWithIndex
          .find((capture, _) => capture.step == heading && family(file = entry.block.file, database = capture.database))
          .map((capture, index) => (entry, capture, captures.drop(index + 1).find(_.database == capture.database)))
      }
      assertEquals(replayed.map(_._1), puts, "every R6 put has a capture")
      replayed.foreach { (entry, capture, after) =>
        val heading = entry.block.heading
        val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource(s"names-${entry.block.file}.tsv")))
        restore(connection, capture, selected)
        val before = researchRows(connection)
        val (status, body, _) = request(client, port, capture.method, capture.path, asked(capture))
        val master = entry.block.body
        if capture.path == "/mcp" && master.startsWith("200 {") then
          assert(toolError(body).nonEmpty || body.contains("\"error\""), s"$heading: $body")
          assertEquals(researchRows(connection), before, heading)
        else if capture.path == "/mcp" then
          assert(master.contains("_Created by an unnamed caller via the MCP at TS_"))
          assertNoDiff(names.of(status, toolText(body)).stripPrefix(s"$status "), master, heading)
        else if master.take(3).toIntOption.exists(_ >= 400) then
          assertEquals(status.toString, master.take(3), heading)
          assertEquals(researchRows(connection), before, heading)
          if heading == "== put refused: strict, a formatting error" then
            val sentence = field(field(answered(entry), "problems").asArray.toVector.flatten.head, "text")
            assert(body.contains(writeToString(sentence)(using JsonCodec.jsonValueCodec)), body)
        else
          val row = field(readFromString(body)(using JsonCodec.jsonValueCodec), "article")
          val uid = field(row, "uid").asString.getOrElse(fail("put uid"))
          val expectedUid = field(field(answered(entry), "article"), "uid").asString.getOrElse(fail("master put uid"))
          val slug = field(row, "slug").asString.getOrElse(fail("put slug"))
          assertEquals(
            bound(connection, query = "SELECT uid::text FROM public.articles WHERE slug = ?", slug = slug),
            Vector(uid)
          )
          assertNoDiff(laid(field(row, "creator")), laid(field(field(answered(entry), "article"), "creator")), heading)
          val named = OracleAnswer(names.names.updated(uid, expectedUid))
          assertNoDiff(sortedAnswer(named.of(status, body)), sortedAnswer(master), heading)
        if !master.take(3).toIntOption.exists(_ >= 400) && !(capture.path == "/mcp" && master.startsWith("200 {")) then
          val slug = (if capture.path == "/mcp" then "zr_culture" else capture.path.stripPrefix("/api/articles/"))
            .takeWhile(_ != '?')
          after.foreach { state =>
            val mine = writtenRows(connection, slug)
            restore(connection, state, selected)
            assertEquals(mine, writtenRows(connection, slug), heading)
          }
      }
    }

  private def setupRows(connection: Connection): Vector[Vector[String]] =
    Vector(
      """SELECT (row_to_json(t)::jsonb - 'uid' - 'origin' - 'added_date' - 'updated_at')::text FROM public.sources t
         ORDER BY citekey COLLATE "C"""",
      """SELECT r FROM (SELECT (row_to_json(t)::jsonb - 'created_at')::text AS r FROM public.edges t) q ORDER BY r COLLATE "C"""",
      """SELECT r FROM (SELECT (row_to_json(t)::jsonb - 'created_at')::text AS r FROM public.source_aliases t) q
         ORDER BY r COLLATE "C"""",
      """SELECT r FROM (SELECT (row_to_json(t)::jsonb - 'id')::text AS r FROM public.source_chunks t) q
         ORDER BY r COLLATE "C"""",
      """SELECT (row_to_json(t)::jsonb - 'updated_at')::text FROM public.articles t ORDER BY slug COLLATE "C"""",
      """SELECT (row_to_json(t)::jsonb - 'id' - 'uid' - 'origin' - 'updated_at' - 'created_at')::text
         FROM public.article_versions t ORDER BY slug COLLATE "C", id"""
    ).map(lines(connection, _)) ++ researchRows(connection).drop(2)

  test("M4 setup: every source write of the four scenarios answers master's and leaves master's rows"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val setups = ResearchOracle.ledger.filter(sourceSetupChecked)
    assertEquals(setups.size, 23)
    val replayed = Vector("articles", "lint", "exchange", "links").flatMap { file =>
      val entries = setups.filter(_.block.file == file)
      val indexed = captures.zipWithIndex.filter((capture, _) => family(file = file, database = capture.database))
      val unnamed = indexed.filter((capture, _) => capture.step.isEmpty && capture.path.startsWith("/api/sources/"))
      val (named, anonymous) =
        entries.partition(entry =>
          indexed.exists((capture, _) => capture.step == entry.block.heading.stripPrefix("== "))
        )
      assertEquals(anonymous.size, unnamed.size, file)
      val found = named.map(entry =>
        entry -> indexed
          .find((capture, _) => capture.step == entry.block.heading.stripPrefix("== "))
          .getOrElse(fail(entry.block.heading))
      ) ++ anonymous.zip(unnamed)
      found.map { case (entry, (capture, index)) =>
        (entry, capture, captures.drop(index + 1).find(_.database == capture.database))
      }
    }
    assertEquals(replayed.size, setups.size)
    withServer("source_setup") { (connection, port, client) =>
      replayed.foreach { (entry, capture, after) =>
        val heading = entry.block.heading
        val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource(s"names-${entry.block.file}.tsv")))
        restore(connection, capture, selected)
        val (status, body, _) = request(client, port, capture.method, capture.path, asked(capture))
        val master = entry.block.body
        val source = field(readFromString(body)(using JsonCodec.jsonValueCodec), "source")
        val uid = field(source, "uid").asString.getOrElse(fail(s"$heading: no uid in $body"))
        val citekey = field(source, "citekey").asString.getOrElse(fail(s"$heading: no citekey"))
        assertEquals(
          bound(connection, query = "SELECT uid::text FROM public.sources WHERE citekey = ?", slug = citekey),
          Vector(uid),
          heading
        )
        val origin = field(source, "origin").asString.getOrElse(fail(s"$heading: no origin"))
        assertEquals(
          bound(connection, query = "SELECT origin::text FROM public.sources WHERE citekey = ?", slug = citekey),
          Vector(origin),
          heading
        )
        val masterSource = field(answered(entry), "source")
        val expectedUid = field(masterSource, "uid").asString.getOrElse(fail("master uid"))
        val expectedOrigin = field(masterSource, "origin").asString.getOrElse(fail("master origin"))
        val instances =
          if names.names.contains(origin) then names.names else names.names.updated(origin, expectedOrigin)
        val named = OracleAnswer(instances.updated(uid, expectedUid))
        assertNoDiff(sortedAnswer(named.of(status, body)), sortedAnswer(master), heading)
        after.foreach { state =>
          val mine = setupRows(connection)
          restore(connection, state, selected)
          assertEquals(mine, setupRows(connection), heading)
        }
      }
    }

  private def patchedRows(connection: Connection, slug: String): Vector[Vector[String]] =
    Vector(
      bound(
        connection,
        query =
          """SELECT ROW(slug, uid, title, kind, body, summary, tags, regions, period, coverage_filter, coverage_reasons,
                      creator, origin, created_at, CASE WHEN slug = ? THEN NULL ELSE updated_at END)::text
           FROM public.articles ORDER BY slug COLLATE "C"""",
        slug = slug
      ),
      lines(
        connection,
        """SELECT ROW(slug, body, summary, updated_at, creator)::text FROM public.article_versions
           ORDER BY slug COLLATE "C", updated_at, id"""
      )
    ) ++ researchRows(connection).drop(2)

  private def versionCreators(connection: Connection, slug: String): Vector[String] =
    bound(
      connection,
      query = "SELECT creator::text FROM public.article_versions WHERE slug = ? ORDER BY id",
      slug = slug
    )

  test("R7: next's own patches, on master's state before each, answer master's and leave master's research rows"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val patches = ResearchOracle.ledger.filter(entry => entry.owner == "R7" && entry.kind == "step")
    assertEquals(patches.size, 32)
    val refusedOtherwise = Map(
      "== patch zr_harbour: refused: a stale ifUpdatedAt" -> 409,
      "== patch zr_harbour: refused: a malformed ifUpdatedAt" -> 400
    )
    val beside = "== patch zr_walls: critique reasons"
    val named = "\"slug\":\"([^\"]+)\"".r
    withServer("patches") { (connection, port, client) =>
      val replayed = patches.flatMap { entry =>
        val heading = entry.block.heading.stripPrefix("== ")
        captures.zipWithIndex
          .find((capture, _) => capture.step == heading && family(file = entry.block.file, database = capture.database))
          .map((capture, index) => (entry, capture, captures.drop(index + 1).find(_.database == capture.database)))
      }
      assertEquals(replayed.map(_._1), patches, "every R7 patch has a capture")
      replayed.foreach { (entry, capture, after) =>
        val heading = entry.block.heading
        val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource(s"names-${entry.block.file}.tsv")))
        restore(connection, capture, selected)
        val before = researchRows(connection)
        val tool = if capture.path == "/mcp" then
          named.findFirstMatchIn(capture.body).flatMap(found => Option(found.group(1)))
        else None
        val sent = tool.getOrElse(capture.path.stripPrefix("/api/articles/").takeWhile(_ != '?'))
        val slug =
          bound(connection, query = "SELECT slug FROM public.article_aliases WHERE alias = ?", slug = sent).headOption
            .getOrElse(sent)
        val versions = versionCreators(connection, slug)
        val (status, body, _) = request(client, port, capture.method, capture.path, asked(capture))
        val master = entry.block.body
        val italic = capture.path == "/mcp" && master.trim.length > 2 && master.trim.startsWith("_") &&
          master.trim.endsWith("_")
        val refused = master.take(3).toIntOption.exists(_ >= 400) || italic
        if italic then
          assertEquals(status, 200, heading)
          assert(toolError(body).nonEmpty, s"$heading: $body")
        else if capture.path == "/mcp" then
          assertNoDiff(names.of(status, toolText(body)).stripPrefix(s"$status "), master, heading)
        else if refused then
          assertEquals(status.toString, refusedOtherwise.get(heading).fold(master.take(3))(_.toString), heading)
          if heading == "== patch zr_harbour: refused: strict, a formatting error" then
            val sentence = field(field(answered(entry), "problems").asArray.toVector.flatten.head, "text")
            assert(body.contains(writeToString(sentence)(using JsonCodec.jsonValueCodec)), body)
        else assertNoDiff(names.of(status, body), master, heading)
        if refused then assertEquals(researchRows(connection), before, heading)
        else
          val written = versionCreators(connection, slug)
          if heading == beside then assertEquals(written, versions, heading)
          else assertEquals(written.size, versions.size + 1, heading)
          after.foreach { state =>
            val excluded = if heading == beside then "" else slug
            val mine = patchedRows(connection, excluded)
            restore(connection, state, selected)
            assertEquals(mine, patchedRows(connection, excluded), heading)
          }
      }
    }

  test("R8: master's history reads answer master's, write nothing, list fifteen and tell the two refusals apart"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val reads = ResearchOracle.ledger.filter(entry => entry.owner == "R8" && entry.kind == "step")
    assertEquals(reads.size, 6)
    val refusals = Map(
      "== GET an unknown version" -> "Unversioned",
      "== GET versions of an unknown article" -> "Missing"
    )
    withServer("versions") { (connection, port, client) =>
      reads.foreach { entry =>
        val heading = entry.block.heading
        val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
        val capture = ResearchOracle.captured(entry, captures).getOrElse(fail(s"no checkpoint $heading"))
        restore(connection, capture, selected)
        val before = researchRows(connection)
        val (status, body, _) = request(client, port, capture.method, capture.path, asked(capture))
        refusals.get(heading) match
          case Some(problem) =>
            assertEquals(status.toString, entry.block.body.take(3), heading)
            val problems = field(readFromString(body)(using JsonCodec.jsonValueCodec), "problems").asArray.toVector
            assertEquals(
              problems.flatten.map(found => field(found, "case").asString.getOrElse(fail("case"))),
              Vector(problem),
              heading
            )
          case None if capture.path == "/mcp" =>
            assertNoDiff(names.of(status, toolText(body)).stripPrefix(s"$status "), entry.block.body, heading)
          case None => assertNoDiff(names.of(status, body), entry.block.body, heading)
        assertEquals(researchRows(connection), before, heading)
        if heading == "== GET versions of harbour" then
          assertEquals(readFromString(body)(using JsonCodec.jsonValueCodec).asArray.map(_.size), Some(15))
      }
    }

  private def boundEach(connection: Connection, query: String, slugs: Vector[String]): Vector[String] =
    val statement = connection.prepareStatement(query)
    try
      slugs.zipWithIndex.foreach((slug, index) => statement.setString(index + 1, slug))
      val result = statement.executeQuery()
      Iterator.continually(result.next()).takeWhile(identity).map(_ => result.getString(1)).toVector
    finally statement.close()

  private def identityRows(connection: Connection): Vector[Vector[String]] =
    Vector(
      "SELECT ROW(uid, kind, origin)::text FROM public.tombstones ORDER BY uid",
      "SELECT ROW(alias, source_uid, origin)::text FROM public.alias_tombstones ORDER BY alias COLLATE \"C\"",
      "SELECT ROW(alias_uid, uid, kind, merge_id)::text FROM public.uid_aliases ORDER BY alias_uid",
      "SELECT ROW(slug, ledger)::text FROM public.review_ledgers ORDER BY slug COLLATE \"C\""
    ).map(lines(connection, _))

  private def renamedRows(connection: Connection, rewritten: Vector[String]): Vector[Vector[String]] =
    Vector(
      boundEach(
        connection,
        query =
          """SELECT ROW(slug, uid, title, kind, body, summary, tags, regions, period, coverage_filter, coverage_reasons,
                      creator, origin, created_at, CASE WHEN slug IN (?, ?) THEN NULL ELSE updated_at END)::text
           FROM public.articles ORDER BY slug COLLATE "C"""",
        slugs = rewritten
      ),
      lines(
        connection,
        """SELECT ROW(slug, body, summary, updated_at, creator)::text FROM public.article_versions
           ORDER BY slug COLLATE "C", updated_at, id"""
      )
    ) ++ researchRows(connection).drop(2) ++ identityRows(connection)

  private def deletedRows(connection: Connection): Vector[Vector[String]] =
    researchRows(connection) ++ identityRows(connection)

  test("R9a: the exchange branch's own article rename preserves its UID, history and aliases before any merge"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val heading = "== lib: rename kings"
    val step = entry(file = "exchange", heading = heading)
    val index = captures.indexWhere(capture => capture.database == "xlib" && capture.step == heading.stripPrefix("== "))
    assert(index >= 0)
    val capture = captures(index)
    val after = captures.drop(index + 1).find(_.database == "xlib").getOrElse(fail("after branch rename"))
    val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-exchange.tsv")))
    withServer("branch_rename") { (connection, port, client) =>
      restore(connection, capture, selected)
      val before = bound(connection, query = "SELECT uid::text FROM public.articles WHERE slug = ?", slug = "zr_kings")
      val (status, body, _) = request(client, port, capture.method, capture.path, capture.body)
      assertNoDiff(names.of(status, body), step.block.body)
      assertEquals(
        bound(connection, query = "SELECT uid::text FROM public.articles WHERE slug = ?", slug = "zr_dynasty"),
        before
      )
      val written = deletedRows(connection)
      restore(connection, after, selected)
      assertEquals(written, deletedRows(connection))
    }

  private def problemCases(body: String): Vector[String] =
    field(readFromString(body)(using JsonCodec.jsonValueCodec), "problems").asArray.toVector.flatten
      .map(found => field(found, "case").asString.getOrElse(fail("case")))

  test("R9a/R9b: next's own rename and delete, on master's state before each, answer master's and leave its rows"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    def step(heading: String): (ResearchOracle.Entry, ResearchOracle.Capture, ResearchOracle.Capture) =
      val found = entry(file = "articles", heading = heading)
      val index =
        captures.indexWhere(capture => capture.database == "art" && capture.step == heading.stripPrefix("== "))
      assert(index >= 0, s"no capture for $heading")
      val after = captures.drop(index + 1).find(_.database == "art").getOrElse(fail(s"no state after $heading"))
      (found, captures(index), after)
    val rewritten = Vector("zr_harbour", "zr_index")
    withServer("renames") { (connection, port, client) =>
      val (rename, renaming, renamed) = step("== rename walls")
      restore(connection, renaming, selected)
      val creators = lines(connection, "SELECT creator::text FROM public.article_versions ORDER BY id")
      val (status, body, _) = request(client, port, renaming.method, renaming.path, renaming.body)
      assertNoDiff(names.of(status, body), rename.block.body)
      val mine = renamedRows(connection, rewritten)
      assertEquals(mine.take(4).map(_.size), Vector(8, 21, 13, 1))
      val written = lines(connection, "SELECT creator::text FROM public.article_versions ORDER BY id")
      assertEquals(written.take(creators.size), creators)
      assertEquals(
        written.drop(creators.size),
        Vector.fill(2)("""{"kind": "unattributed", "surface": "rest"}""")
      )
      restore(connection, renamed, selected)
      assertEquals(mine, renamedRows(connection, rewritten))
      Vector(
        "== rename refused: taken" -> "Taken",
        "== rename refused: invalid" -> "Malformed",
        "== rename refused: unknown" -> "Missing"
      ).foreach { (heading, problem) =>
        val (refusal, before, _) = step(heading)
        restore(connection, before, selected)
        val unchanged = renamedRows(connection, rewritten)
        val (refusedStatus, refusedBody, _) = request(client, port, before.method, before.path, before.body)
        assertEquals(refusedStatus.toString, refusal.block.body.take(3), heading)
        assertEquals(problemCases(refusedBody), Vector(problem), heading)
        assertEquals(renamedRows(connection, rewritten), unchanged, heading)
      }
      val (delete, deleting, deleted) = step("== delete the citing article")
      restore(connection, deleting, selected)
      val (deleteStatus, deleteBody, _) = request(client, port, deleting.method, deleting.path, deleting.body)
      assertNoDiff(names.of(deleteStatus, deleteBody), delete.block.body)
      val gone = deletedRows(connection)
      assertEquals(gone.headOption.map(_.size), Some(7))
      restore(connection, deleted, selected)
      assertEquals(gone, deletedRows(connection))
      assertEquals(lines(connection, "SELECT kind FROM public.tombstones ORDER BY kind"), Vector("article"))
      val (again, before, _) = step("== delete it again")
      restore(connection, before, selected)
      val (againStatus, againBody, _) = request(client, port, before.method, before.path, before.body)
      assertEquals(againStatus.toString, again.block.body.take(3))
      assertEquals(problemCases(againBody), Vector("Missing"))
      assertEquals(deletedRows(connection), gone)
    }

  private def referredRows(connection: Connection, rewritten: Vector[String]): Vector[Vector[String]] =
    val asked = if rewritten.isEmpty then "(NULL)" else rewritten.map(_ => "?").mkString("(", ", ", ")")
    Vector(
      boundEach(
        connection,
        query =
          s"""SELECT ROW(slug, uid, title, kind, body, summary, tags, regions, period, coverage_filter, coverage_reasons,
                       creator, origin, created_at, CASE WHEN slug IN $asked THEN NULL ELSE updated_at END)::text
            FROM public.articles ORDER BY slug COLLATE "C"""",
        slugs = rewritten
      ),
      lines(
        connection,
        """SELECT ROW(slug, body, summary, updated_at, creator)::text FROM public.article_versions
           ORDER BY slug COLLATE "C", updated_at, id"""
      ),
      lines(
        connection,
        """SELECT ROW(citekey, uid, title, summary, notes, origin)::text FROM public.sources
           ORDER BY citekey COLLATE "C""""
      ),
      lines(connection, """SELECT ROW(alias, citekey)::text FROM public.source_aliases ORDER BY alias COLLATE "C"""")
    ) ++ researchRows(connection).drop(2) ++ identityRows(connection)

  test("R9c: next's own source rename and deletes, on master's state before each, answer master's and leave its rows"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    def step(heading: String): (ResearchOracle.Entry, ResearchOracle.Capture, ResearchOracle.Capture) =
      val found = entry(file = "articles", heading = heading)
      val index =
        captures.indexWhere(capture => capture.database == "art" && capture.step == heading.stripPrefix("== "))
      assert(index >= 0, s"no capture for $heading")
      val after = captures.drop(index + 1).find(_.database == "art").getOrElse(fail(s"no state after $heading"))
      (found, captures(index), after)
    val rewritten = Vector("zr_city_walls", "zr_culture", "zr_imported", "zr_messy")
    withServer("referrers") { (connection, port, client) =>
      val (rename, renaming, renamed) = step("== rename alpha (cited)")
      restore(connection, renaming, selected)
      val versions = lines(connection, "SELECT id::text FROM public.article_versions ORDER BY id").size
      val (status, body, _) = request(client, port, renaming.method, renaming.path, renaming.body)
      assertNoDiff(names.of(status, body), rename.block.body)
      val mine = referredRows(connection, rewritten)
      val written = lines(connection, "SELECT creator::text FROM public.article_versions ORDER BY id")
      assertEquals(written.drop(versions), Vector.fill(4)("""{"kind": "unattributed", "surface": "rest"}"""))
      restore(connection, renamed, selected)
      assertEquals(mine, referredRows(connection, rewritten))
      val (refusal, cited, _) = step("== delete eps refused (cited)")
      restore(connection, cited, selected)
      val unchanged = referredRows(connection, Vector.empty)
      val (refusedStatus, refusedBody, _) = request(client, port, cited.method, cited.path, cited.body)
      assertEquals(refusedStatus.toString, refusal.block.body.take(3))
      assertEquals(problemCases(refusedBody), Vector("Referenced"))
      assertEquals(referredRows(connection, Vector.empty), unchanged)
      val (delete, deleting, deleted) = step("== delete eps")
      assertEquals(deleted.step, "rows after the renames and deletes")
      restore(connection, deleting, selected)
      val (deleteStatus, deleteBody, _) = request(client, port, deleting.method, deleting.path, deleting.body)
      assertNoDiff(names.of(deleteStatus, deleteBody), delete.block.body)
      assertEquals(
        lines(
          connection,
          "SELECT ROW(id, list, text, status, topic, creator::text)::text FROM public.queue_items ORDER BY id"
        ),
        Vector(
          s"""(1,log,"deleted zreps1999_lost (A Lost Report): 1 chunks",open,${TestComposition.clock
              .instant()
              .toString
              .take(10)},"{""kind"": ""manual"", ""surface"": ""internal""}")"""
        )
      )
      val gone = referredRows(connection, Vector.empty)
      assertEquals(gone.headOption.map(_.size), Some(7))
      restore(connection, deleted, selected)
      assertEquals(gone, referredRows(connection, Vector.empty))
    }

  test("R2/R9a: after next's own rename, the brief views by the old slug and of the index are master's"):
    val captures = checkedCaptures
    val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    withReads("renamed") { (connection, reads) =>
      val renaming = ResearchOracle
        .captured(entry(file = "articles", heading = "== rename walls"), captures)
        .getOrElse(fail("no rename checkpoint"))
      restore(connection, renaming, tables(captures))
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      val done = reads.writing.rename(
        slug = Slug("zr_walls"),
        to = Slug("zr_city_walls"),
        Creator.Unattributed(Creator.Surface.Rest)
      )
      assertEquals(done.map(_.rewritten), Right(Vector(Slug("zr_harbour"), Slug("zr_index"))))
      val controllers = ArticlesControllers(reads.articles, reads.sources)
      Vector(
        "== GET by the old slug" -> Slug.Asked("zr_walls"),
        "== GET the index after the rename" -> Slug.Asked("zr_index")
      ).foreach { (heading, asked) =>
        val view = controllers.view(asked).getOrElse(fail(s"no view in $heading"))
        val brief = writeToString(PutControllers.wire(view, Vector.empty, None))
        assertNoDiff(names.of(200, brief), entry(file = "articles", heading = heading).block.body, heading)
      }
    }

  test("R2/R9c: after next's own source rename, the walls' brief view is master's"):
    val captures = checkedCaptures
    val names = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    withReads("source_renamed") { (connection, reads) =>
      val renaming = ResearchOracle
        .captured(entry(file = "articles", heading = "== rename alpha (cited)"), captures)
        .orElse(captures.find(capture => capture.database == "art" && capture.step == "rename alpha (cited)"))
        .getOrElse(fail("no source rename checkpoint"))
      restore(connection, renaming, tables(captures))
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val done = reads.sources.rename(
        citekey = Citekey("zralpha1990_walls"),
        to = Citekey("zralpha1991_walls"),
        creator = Creator.Unattributed(Creator.Surface.Rest)
      )
      assert(done.isRight, done.toString)
      val heading = "== GET walls after the source's rename"
      val view = ArticlesControllers(reads.articles, reads.sources)
        .view(Slug.Asked("zr_city_walls"))
        .getOrElse(fail(s"no view in $heading"))
      val brief = writeToString(PutControllers.wire(view, Vector.empty, None))
      assertNoDiff(names.of(200, brief), entry(file = "articles", heading = heading).block.body, heading)
    }

  test("R2/R6: the formatting field of master's full views and article puts is next's, links resolved"):
    val captures = checkedCaptures
    val cases = Vector(
      ("articles", "== GET /api/articles/zr_walls", "== GET /api/articles/zr_walls", WireSlug("zr_walls")),
      (
        "articles",
        "== GET /api/articles/zr_walls?brief=true",
        "== GET /api/articles/zr_walls?brief=true",
        WireSlug("zr_walls")
      ),
      ("articles", "== GET /api/articles/zr_harbour", "== GET /api/articles/zr_harbour", WireSlug("zr_harbour")),
      ("articles", "== GET /api/articles/zr_index", "== GET /api/articles/zr_index", WireSlug("zr_index")),
      ("articles", "== GET /api/articles/ZR_WALLS", "== GET /api/articles/ZR_WALLS", WireSlug("ZR_WALLS")),
      ("articles", "== put messy (formatting to repair)", "== lint messy", WireSlug("zr_messy")),
      ("lint", "== put filler", "== lint dangling-article-links", WireSlug("zr_filler")),
      (
        "lint",
        "== put escaped (escaped links, a dangling one)",
        "== lint dangling-article-links",
        WireSlug("zr_escaped")
      ),
      (
        "lint",
        "== put unpaired (cites alpha without its critic beta)",
        "== lint dangling-article-links",
        WireSlug("zr_unpaired")
      ),
      ("lint", "== put format (markdown problems)", "== lint dangling-article-links", WireSlug("zr_format"))
    )
    withReads("formatting") { (connection, reads) =>
      cases.foreach { (file, heading, read, slug) =>
        val step = entry(file = file, heading = heading)
        val at =
          ResearchOracle.captured(entry(file = file, heading = read), captures).getOrElse(fail(s"no checkpoint $read"))
        restore(connection, at, tables(captures))
        val found = reads.formatting.lint(slug).getOrElse(fail(heading))
        val issues = Json.Arr(
          found.issues.map(issue => readFromString(writeToString(issue))(using JsonCodec.jsonValueCodec))
        )
        assertNoDiff(
          OracleAnswer.laidOut(OracleAnswer.sorted(issues)),
          OracleAnswer.laidOut(OracleAnswer.sorted(field(answered(step), "formatting"))),
          heading
        )
      }
    }

  final private case class Answered(method: String, path: String, status: Int, body: String)

  private def reviewAnswers: Vector[Answered] =
    ResearchOracle.resource("review-answers.jsonl").linesIterator.toVector.map { line =>
      val fields = readFromString(line)(using JsonCodec.jsonValueCodec).asObject.getOrElse(fail("no review answer"))
      def text(name: String): String = fields(name).flatMap(_.asString).getOrElse(fail(s"no review $name"))
      Answered(
        method = text("method"),
        path = text("path"),
        text("status").toIntOption.getOrElse(fail("no status")),
        body = text("body")
      )
    }

  private def laid(body: String): String =
    OracleAnswer.laidOut(OracleAnswer.sorted(readFromString(body)(using JsonCodec.jsonValueCodec)))

  private def reviewRows(connection: Connection): Vector[Vector[String]] =
    Vector(
      "SELECT ROW(slug, ledger, updated_at, creator, created_at)::text FROM public.review_ledgers ORDER BY slug",
      "SELECT ROW(id, manager_id, kind, target, status, attempts, run_id, outcome, updated_at)::text " +
        "FROM public.manager_items ORDER BY id",
      "SELECT ROW(job_id, seq, attempt, name)::text FROM public.agent_steps ORDER BY job_id, seq, attempt",
      "SELECT ROW(id, kind, status, created_at)::text FROM public.jobs ORDER BY id",
      "SELECT ROW(slug, title, status)::text FROM public.goals ORDER BY slug",
      "SELECT ROW(goal_slug, kind, ref)::text FROM public.goal_links ORDER BY goal_slug, kind, ref",
      "SELECT ROW(id, kind, state, subject)::text FROM public.approvals ORDER BY id"
    ).map(lines(connection, _))

  test("R10b/R2: the populated review and the list's rows over REST and MCP are master's whole"):
    val captures = checkedCaptures
    val capture = captures.find(_.database == "review").getOrElse(fail("no populated review fixture"))
    val answers = reviewAnswers
    assertEquals(answers.size, 6)
    val reads = answers.filter(answer =>
      answer.path.endsWith("/review") || answer.path == "/mcp" || answer.path.startsWith("/api/articles?")
    )
    assertEquals(reads.size, 5)
    withServer("review") { (connection, port, client) =>
      restore(connection, capture, tables(captures))
      val before = reviewRows(connection)
      assertEquals(before.headOption.map(_.size), Some(1))
      reads.foreach { answer =>
        val asked = if answer.path == "/mcp" then
          """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"article_review","arguments":{"slug":"zzrev-running"}}}"""
        else ""
        val (status, body, _) = request(client, port, answer.method, answer.path, asked)
        assertEquals(status, answer.status, answer.path)
        if answer.path == "/mcp" then assertNoDiff(toolText(body), toolText(answer.body))
        else if status == 404 then assertEquals(problemCases(body), Vector("Missing"), answer.path)
        else assertNoDiff(laid(body), laid(answer.body), answer.path)
      }
      assertEquals(reviewRows(connection), before)
    }

  private def pageRows(connection: Connection): Vector[Vector[String]] =
    Vector(
      "SELECT row_to_json(a)::text FROM public.articles a ORDER BY slug COLLATE \"C\"",
      "SELECT row_to_json(a)::text FROM public.article_versions a ORDER BY id",
      "SELECT row_to_json(a)::text FROM public.article_links a ORDER BY src_slug, target_kind, target",
      "SELECT row_to_json(a)::text FROM public.article_aliases a ORDER BY alias",
      "SELECT row_to_json(a)::text FROM public.article_critique_reasons a ORDER BY slug, src, dst",
      "SELECT row_to_json(a)::text FROM public.review_ledgers a ORDER BY slug",
      "SELECT row_to_json(a)::text FROM public.sources a ORDER BY citekey"
    ).map(lines(connection, _))

  test("R16: all eight article page requests match master's captured pages under the shared shell and class policy"):
    val captures = checkedCaptures
    val pages = ResearchOracle.ledger.filter(_.owner == "R16")
    assertEquals(pages.size, 8)
    withServer("article_pages") { (connection, port, client) =>
      pages.foreach { entry =>
        val capture = ResearchOracle.captured(entry, captures).getOrElse(fail(entry.block.heading))
        restore(connection, capture, tables(captures))
        val before = pageRows(connection)
        val (status, body, location) = request(client, port, capture.method, capture.path, "")
        val answer = if capture.path == "/articles" then s"$status $location" else s"$status $body"
        assertNoDiff(answer, PageCapture(entry.block.body).adapted, entry.block.heading)
        assertEquals(pageRows(connection), before, entry.block.heading)
      }
    }

  test(
    "R16: the populated review's article page matches master's captured history, goals and badge without GET writes"
  ):
    val captures = checkedCaptures
    val capture = captures.find(_.database == "review").getOrElse(fail("no review fixture"))
    val answer = reviewAnswers.find(_.path.startsWith("/article/")).getOrElse(fail("no review page"))
    withServer("review_page") { (connection, port, client) =>
      restore(connection, capture, tables(captures))
      val before = pageRows(connection) ++ reviewRows(connection)
      val (status, body, _) = request(client, port, answer.method, answer.path, "")
      assertEquals(status, answer.status)
      assertNoDiff(body, PageCapture(answer.body).adapted)
      assertEquals(pageRows(connection) ++ reviewRows(connection), before)
    }

  test("R10b: the list rows' review badges are master's, read for the whole page at once"):
    val captures = checkedCaptures
    val capture = captures.find(_.database == "review").getOrElse(fail("no populated review fixture"))
    val listed = reviewAnswers.find(_.path.startsWith("/api/articles?")).getOrElse(fail("no list answer"))
    val rows = field(readFromString(listed.body)(using JsonCodec.jsonValueCodec), "articles").asArray.toVector.flatten
    assertEquals(rows.size, 2)
    val slugs = Vector(Slug("zzrev-fresh"), Slug("zzrev-running"))
    assertEquals(
      rows.map(row => field(row, "slug").asString.getOrElse(fail("slug"))),
      Vector("zzrev-fresh", "zzrev-running")
    )
    withReads("review_badges") { (connection, reads) =>
      restore(connection, capture, tables(captures))
      val badges = reads.reviews.badges(slugs.toSet).getOrElse(fail("no badges"))
      slugs.zip(rows).foreach { (slug, row) =>
        val badge = badges.getOrElse(slug, fail(s"no badge of $slug"))
        assertNoDiff(
          laid(writeToString(ReviewControllers.badge(badge))),
          OracleAnswer.laidOut(OracleAnswer.sorted(field(row, "review"))),
          slug
        )
      }
    }

  test("R11: every check of a draft answers master's (problems by their sentences) and writes nothing"):
    val captures = checkedCaptures
    val selected = tables(captures)
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    val checks = ResearchOracle.ledger.filter(found => found.owner == "R11")
    assertEquals(checks.size, 9)
    def rows(connection: Connection): Vector[Vector[String]] =
      writtenRows(connection, "") ++ Vector(
        lines(connection, "SELECT ROW(slug, ledger, updated_at)::text FROM public.review_ledgers ORDER BY slug"),
        lines(connection, "SELECT ROW(uid, kind)::text FROM public.tombstones ORDER BY uid")
      )
    withServer("checks") { (connection, port, client) =>
      checks.foreach { step =>
        val capture = ResearchOracle.captured(step, captures).getOrElse(fail(step.block.heading))
        restore(connection, capture, selected)
        val before = rows(connection)
        val (status, body, _) = request(client, port, capture.method, capture.path, asked(capture))
        val heading = step.block.heading
        if capture.path == "/mcp" then assertNoDiff(toolText(body), step.block.body, heading)
        else if status >= 400 then
          assertEquals(status.toString, step.block.body.take(3), heading)
          val expected = field(answered(step), "problems").asArray.toVector.flatten
            .map(found => field(found, "text").asString.getOrElse(fail("text")))
          val actual = field(readFromString(body)(using JsonCodec.jsonValueCodec), "problems").asArray.toVector.flatten
            .map(found => field(found, "text").asString.getOrElse(fail("text")))
          if status == 400 then assertEquals(actual, expected, heading)
          else assertEquals(problemCases(body), Vector("Missing"), heading)
        else
          assertNoDiff(
            bySentence(answers.of(status, body), nextProblem),
            bySentence(step.block.body, masterProblem),
            heading
          )
        assertEquals(rows(connection), before, heading)
      }
    }
