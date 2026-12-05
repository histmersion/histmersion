package com.histmersion.server

import com.histmersion.config.library.LibraryConfig
import com.histmersion.config.settings.Layers
import com.histmersion.domain.library.citations.{Articles, CitationService, Edge, PostgresEdgeRepository}
import com.histmersion.domain.library.findings.{FindingService, PostgresFindingRepository}
import com.histmersion.domain.catalogue.places.{PlaceScopeService, PostgresPlaceScopeRepository}
import com.histmersion.domain.library.query.QueryService
import com.histmersion.domain.library.search.{PostgresSearchRepository, SearchService}
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.domain.library.oracle.LibraryOracle.{Planned, Snapshot}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.{ArticleMentions, PostgresSourceRepository, SourceService}
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale
import munit.FunSuite
import scala.concurrent.duration.Duration
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class LibraryOracleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def answers: OracleAnswer = OracleAnswer(OracleAnswer.names(LibraryOracle.resource("names.tsv")))

  private def replayed(snapshot: Snapshot): Vector[(String, OracleAnswer.Block)] =
    LibraryOracle.files.flatMap { file =>
      val blocks = OracleAnswer.blocks(LibraryOracle.resource(s"$file.txt"))
      LibraryOracle.planned(file).zip(blocks).collect {
        case ((step, Planned.Replayed(on)), block) if on.ordinal == snapshot.ordinal =>
          assertEquals(block.name, step.name)
          (file, block)
      }
    }

  private def get(backend: SyncBackend, port: Int, path: String): String =
    val answer = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port$path")).send(backend)
    answers.of(answer.code.code, answer.body.merge)

  private def posted(backend: SyncBackend, port: Int, post: LibraryOracleReplay.Post): String =
    val answer = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port${post.path}"))
      .header("Content-Type", "application/json")
      .body(post.body)
      .send(backend)
    answers.of(answer.code.code, answer.body.merge)

  private def called(backend: SyncBackend, port: Int, call: LibraryOracleReplay.Call): (Boolean, String) =
    val request =
      s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"${call.tool}","arguments":${call.arguments}}}"""
    val body = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
      .header("Content-Type", "application/json")
      .body(request)
      .send(backend)
      .body
      .merge
    val result = readFromString(body)(using JsonCodec.jsonValueCodec).asObject.flatMap(_("result")).flatMap(_.asObject)
    val refused = result.flatMap(_("isError")).flatMap(_.asBoolean).contains(true)
    val text = result
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(body)
    (refused, answers.tool(text))

  private def replay(snapshot: Snapshot): Vector[String] =
    val suite = s"replay${snapshot.toString.toLowerCase(Locale.ROOT)}"
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-oracle-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(
          suite,
          LibraryOracle.resource(s"fixture-${snapshot.toString.toLowerCase(Locale.ROOT)}.sql")
        )
        val library = Layers
          .of(bundled, Layers.UserFile.none, Map.empty)
          .left
          .map(_.toString)
          .flatMap(layers => LibraryConfig.settings(layers.resolved).left.map(_.toString))
          .fold(problem => fail(problem), identity)
        val sources = SourceService(
          transactor = database.transactor,
          repository = PostgresSourceRepository(),
          site = SourceService.Site(
            clock = TestComposition.clock,
            passages = library.limits,
            fullText = library.fullTextChars,
            mentions = ArticleMentions.Known(
              Map(
                Citekey("zqalpha1990_tell") -> Vector(
                  ArticleMentions.Mention(
                    slug = ArticleMentions.Slug("zq_article"),
                    title = Some(ArticleMentions.Title("Zq walls"))
                  )
                )
              )
            )
          )
        )
        val citations = CitationService(
          transactor = database.transactor,
          repository = PostgresEdgeRepository(),
          site = CitationService.Site(
            sources = sources,
            articles = Articles.Known(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls"))),
            depth = library.graph.depth,
            deepest = library.graph.maxDepth
          )
        )
        val findings = FindingService(
          transactor = database.transactor,
          repository = PostgresFindingRepository(),
          sources = sources
        )
        val search = SearchService(
          transactor = database.transactor,
          repository = PostgresSearchRepository(),
          site = SearchService.Site(
            places = PlaceScopeService(transactor = database.transactor, repository = PostgresPlaceScopeRepository()),
            snippet = library.searching.snippet.words
          )
        )
        database.queryAccess { reader =>
          val composition = TestComposition(bundled, Vector(loopback), TestComposition.owner)
            .serving(
              sources = sources,
              search = search,
              findings = findings,
              citations = citations,
              query = QueryService(reader, TestComposition.clock)
            )
          Scope.supervised {
            val binding = summon[Scope].lending(
              NettySyncServer(composition.options)
                .host("127.0.0.1")
                .port(0)
                .addEndpoints(composition.served.toList)
                .start()
            )
            val client = DefaultSyncBackend()
            try
              replayed(snapshot).flatMap { (file, block) =>
                LibraryOracleReplay.expected(file, block.name) match
                  case LibraryOracleReplay.Expected.NotYet(_)                     => None
                  case expected if LibraryOracleReplay.call(block.name).isDefined =>
                    val call = LibraryOracleReplay.call(block.name).getOrElse(fail(s"no call for ${block.name}"))
                    val (refused, actual) = called(client, binding.port, call)
                    val wanted = expected match
                      case LibraryOracleReplay.Expected.Reworded(adjusted, _) => Some(adjusted(block.answer))
                      case LibraryOracleReplay.Expected.Refused(_)            => None
                      case _                                                  => Some(block.answer)
                    wanted match
                      case Some(text) if refused || actual != text =>
                        Some(s"$file: ${block.name}\n--- master\n$text\n--- next${
                            if refused then " (refused)" else ""
                          }\n$actual")
                      case None if !refused => Some(s"$file: ${block.name}: master refused, next answered\n$actual")
                      case _                => None
                  case expected =>
                    val actual = LibraryOracleReplay.posted(block.name) match
                      case Some(post) => posted(client, binding.port, post)
                      case None       =>
                        val path = LibraryOracleReplay.path(block.name).getOrElse(fail(s"no request for ${block.name}"))
                        get(client, binding.port, path)
                    expected match
                      case LibraryOracleReplay.Expected.Same if actual != block.answer =>
                        Some(s"$file: ${block.name}\n--- master\n${block.answer}\n--- next\n$actual")
                      case LibraryOracleReplay.Expected.Reworded(adjusted, _) if actual != adjusted(block.answer) =>
                        Some(
                          s"$file: ${block.name}\n--- master, adjusted\n${adjusted(block.answer)}\n--- next\n$actual"
                        )
                      case LibraryOracleReplay.Expected.Without(fields, _)
                          if actual != OracleAnswer.without(block.answer, fields) =>
                        val trimmed = OracleAnswer.without(block.answer, fields)
                        Some(s"$file: ${block.name}\n--- master, trimmed\n$trimmed\n--- next\n$actual")
                      case LibraryOracleReplay.Expected.SameStatus(_) if actual.take(4) != block.answer.take(4) =>
                        Some(s"$file: ${block.name}: master answered ${block.answer.take(3)}, next ${actual.take(3)}")
                      case _ => None
              }
            finally client.close()
          }
        }
      }
    }

  Snapshot.values.foreach { snapshot =>
    test(s"master's answers on the ${snapshot.toString.toLowerCase(Locale.ROOT)} fixture are next's, over HTTP"):
      assertEquals(replay(snapshot).mkString("\n\n"), "")
  }

  test("every replayed step is served alike, answered with master's status for a recorded reason, or not yet"):
    val counted = Snapshot.values.toVector
      .flatMap(replayed)
      .map((file, block) => LibraryOracleReplay.expected(file, block.name))
      .groupMapReduce {
        case LibraryOracleReplay.Expected.Same           => "same"
        case LibraryOracleReplay.Expected.Without(_, _)  => "without"
        case LibraryOracleReplay.Expected.SameStatus(_)  => "status"
        case LibraryOracleReplay.Expected.NotYet(_)      => "not yet"
        case LibraryOracleReplay.Expected.Reworded(_, _) => "reworded"
        case LibraryOracleReplay.Expected.Refused(_)     => "refused"
      }(_ => 1)(_ + _)
    assertEquals(counted, LibraryOracleReplay.counted)
