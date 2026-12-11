package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.domain.catalogue.places.{PlaceScopeService, PostgresPlaceScopeRepository}
import com.histmersion.domain.library.citations.{CitationService, PostgresEdgeRepository}
import com.histmersion.domain.library.search.{PostgresSearchRepository, SearchService}
import com.histmersion.domain.library.findings.{FindingService, PostgresFindingRepository}
import com.histmersion.domain.library.sources.{PostgresSourceRepository, Source, SourceService}
import com.histmersion.domain.research.articles.{ArticleService, PostgresArticleRepository}
import com.histmersion.server.views.{ArticleMentioning, ArticleTitles}
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.identity.Ids
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import java.sql.{Connection, DriverManager}
import java.util.Random
import munit.FunSuite
import scala.concurrent.duration.Duration
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class ResearchOracleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(10, "min")

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def checkedCaptures: Vector[ResearchOracle.Capture] =
    assert(
      ResearchOracle.available("captures.jsonl"),
      "R0 notYet: pinned-master checkpoints are missing; run scripts/dev/library-oracle-fixture.sh 55473 research"
    )
    ResearchOracle.captures

  private def tables(captures: Vector[ResearchOracle.Capture]): Vector[String] =
    captures
      .map(_.fixture)
      .distinct
      .flatMap { name =>
        ResearchOracle.resource(name).linesIterator.collect {
          case line if line.startsWith("INSERT INTO public.") =>
            line.stripPrefix("INSERT INTO public.").takeWhile(_ != ' ')
        }
      }
      .distinct
      .sorted

  private def restore(connection: Connection, capture: ResearchOracle.Capture, tables: Vector[String]): Unit =
    val statement = connection.createStatement()
    try
      val _ = statement.execute("SET session_replication_role = replica")
      if tables.nonEmpty then
        val _ = statement.execute(
          s"TRUNCATE ${tables.map(table => s"public.$table").mkString(", ")} RESTART IDENTITY CASCADE"
        )
      val _ = statement.execute(ResearchOracle.resource(capture.fixture))
    finally statement.close()

  private def withServer[A](suite: String)(run: (Connection, Int, SyncBackend) -> A): A =
    TestDatabase.scratch(s"research_r0_$suite") { settings =>
      TestDatabase.opened(settings, Instance.Holder("research-oracle-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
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
          referrers = Source.Referrer.Registry.none
        )
        val composition = TestComposition(
          "histmersion { server { port = 8000 } }",
          Vector(loopback),
          TestComposition.owner,
          articles = articles
        ).serving(
          sources = sources,
          findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
          citations = CitationService(
            transactor = database.transactor,
            repository = PostgresEdgeRepository(),
            site = CitationService.Site(
              sources = sources,
              articles = ArticleTitles(articles),
              depth = library.graph.depth,
              deepest = library.graph.maxDepth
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
          try run(connection, binding.port, backend)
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
      case other => fail(s"R0 never replays a fixture-producing write: $other $path")
    (response.code.code, response.body.fold(identity, identity), response.header("Location").getOrElse("-"))

  private def refusal(entry: ResearchOracle.Entry): Boolean =
    entry.block.body.take(3).toIntOption.exists(_ >= 400)

  private def toolText(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    readFromString(payload)(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(fail(s"no MCP text in $body"))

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

  ResearchOracle.ledger.foreach { entry =>
    test(s"${entry.status} ${entry.owner}: ${entry.block.file}:${entry.block.line} ${entry.block.heading}"):
      assert(entry.owner.nonEmpty)
      assert(entry.prerequisites.nonEmpty)
      assert(entry.checkpoint.nonEmpty)
      entry.status match
        case "notYet"   => assert(entry.owner.nonEmpty)
        case "same"     => assert(entry.method.nonEmpty, "a fixture never proves its prerequisite write")
        case "intended" =>
          assert(entry.method.nonEmpty, "a fixture never proves its prerequisite write")
          assert(refusal(entry), s"${entry.block.heading}: only a refusal's body differs, by migration.md §6")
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
          val (status, body, location) = request(client, port, capture.method, capture.path, capture.body)
          entry.status match
            case "notYet" => assert(status < 500, s"${entry.owner} ${entry.block.heading}: $status $body")
            case "same"   =>
              val actual = if capture.path == "/mcp" then answers.of(status, toolText(body)).stripPrefix(s"$status ")
              else if capture.path == "/articles" then s"$status $location"
              else answers.of(status, body)
              assertNoDiff(actual, entry.block.body)
            case "intended" =>
              assertEquals(status.toString, entry.block.body.take(3), entry.block.heading)
              val error = readFromString(body)(using JsonCodec.jsonValueCodec).asObject
              assert(error.flatMap(_("outcome")).flatMap(_.asString).nonEmpty, s"${entry.block.heading}: $body")
              assert(error.flatMap(_("problems")).flatMap(_.asArray).exists(_.nonEmpty), entry.block.heading)
            case other => fail(s"no implemented replay policy for $other")
        }
      }
  }

  test("notYet R3: zr_walls coverage is master's but for the free-text search whose chunks R0 did not capture"):
    val captures = checkedCaptures
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    def entry(heading: String): ResearchOracle.Entry =
      ResearchOracle.ledger
        .find(found => found.block.file == "articles" && found.block.heading == heading)
        .getOrElse(fail(s"no ledger entry $heading"))
    val walls = entry("== GET coverage of zr_walls")
    val tool = entry("== tool article_coverage")
    def unmethodical(text: String): String = text.linesIterator.filterNot(_.startsWith("_Method:")).mkString("\n")
    withServer("coverage") { (connection, port, client) =>
      val read = ResearchOracle.captured(walls, captures).getOrElse(fail("no walls checkpoint"))
      restore(connection, read, tables(captures))
      val (status, body, _) = request(client, port, read.method, read.path, read.body)
      assertNoDiff(
        OracleAnswer.without(answers.of(status, body), Set("searches")),
        OracleAnswer.without(walls.block.body, Set("searches"))
      )
      val called = ResearchOracle.captured(tool, captures).getOrElse(fail("no tool checkpoint"))
      restore(connection, called, tables(captures))
      val (toolStatus, toolBody, _) = request(client, port, called.method, called.path, called.body)
      assertNoDiff(
        unmethodical(answers.of(toolStatus, toolText(toolBody)).stripPrefix(s"$toolStatus ")),
        unmethodical(tool.block.body)
      )
    }

  test("notYet R10b: populated review reads over REST, MCP, list and page await the automation read adapter"):
    val captures = checkedCaptures
    val capture = captures.find(_.database == "review").getOrElse(fail("no populated review fixture"))
    val reads = ResearchOracle.resource("review-answers.jsonl").linesIterator.toVector
    assertEquals(reads.size, 6)
    withServer("review") { (connection, port, client) =>
      restore(connection, capture, tables(captures))
      reads.foreach { line =>
        val fields = readFromString(line)(using JsonCodec.jsonValueCodec).asObject.getOrElse(fail("no review answer"))
        def field(name: String): String = fields(name).flatMap(_.asString).getOrElse(fail(s"no review $name"))
        val body = if field("path") == "/mcp" then
          """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"article_review","arguments":{"slug":"zzrev-running"}}}"""
        else ""
        val (status, answer, _) = request(client, port, field("method"), field("path"), body)
        assert(status < 500, answer)
      }
    }
