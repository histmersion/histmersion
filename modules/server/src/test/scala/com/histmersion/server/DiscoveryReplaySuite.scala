package com.histmersion
package server

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.{Articles, CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.rows
import util.runtime.Scope
import util.settings.Access

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import scala.concurrent.duration.Duration
import scala.io.Source

final class DiscoveryReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def blocks: Vector[OracleAnswer.Block] =
    val source = Source.fromResource("oracle/acquisition/discovery.txt")
    try OracleAnswer.blocks(source.mkString)
    finally source.close()

  private val answers = OracleAnswer(Map.empty)

  private def asked(answer: String): Vector[String] = answer.linesIterator.filter(_.startsWith("  > GET ")).toVector

  private def answered(answer: String): String =
    answer.linesIterator.filterNot(_.startsWith("  > GET ")).mkString("\n")

  private def sent(client: SyncBackend, port: Int, method: String, path: String, body: String): String =
    val answer = basicRequest
      .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .header("Content-Type", "application/json")
      .body(body)
      .send(client)
    answers.of(answer.code.code, answer.body.merge)

  private def tool(client: SyncBackend, port: Int, name: String, arguments: String): String =
    val request =
      s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
    val body = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
      .header("Content-Type", "application/json")
      .body(request)
      .send(client)
      .body
      .merge
    readFromString(body)(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .fold(body)(answers.tool)

  private def put(title: String, year: Int, author: String, doi: Option[String], status: String): String =
    val written = doi.fold("null")(found => s"\"$found\"")
    s"""{"title":"$title","authors":["$author"],"year":$year,"doi":$written,"status":"$status","summary":"A study: $title."}"""

  private def replayed: (Vector[String], Vector[(String, String, String)], Int) =
    TestDatabase.scratch("a1discovery") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a1-discovery-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        served(database) { (client, port, upstream, drain) =>
          val step = DiscoveryReplay.step(client, port, sent, tool, put, drain)
          val mismatches = blocks.flatMap { block =>
            val _ = upstream.taken()
            val ours = step(block.name)
            val requests = upstream.taken().map(line => answers.tool(s"  > $line"))
            val calls = Option.when(requests != asked(block.answer))(
              s"${block.name}: upstream asked\n--- master\n${asked(block.answer).mkString("\n")}\n--- next\n${requests.mkString("\n")}"
            )
            val master = answered(block.answer)
            val compared = DiscoveryReplay.expected(block.name) match
              case DiscoveryReplay.Expected.Same =>
                Option.when(ours != master)(s"${block.name}\n--- master\n$master\n--- next\n$ours")
              case DiscoveryReplay.Expected.Without(fields, _) =>
                val trimmed = LibraryWrittenReplay.trimmed(master, fields)
                val next = LibraryWrittenReplay.trimmed(ours, fields)
                Option.when(next != trimmed)(s"${block.name}\n--- master, trimmed\n$trimmed\n--- next\n$next")
              case DiscoveryReplay.Expected.SameStatus(_) =>
                Option.when(ours.take(4) != master.take(4))(
                  s"${block.name}: master answered ${master.take(3)}, next ${ours.take(3)}"
                )
              case DiscoveryReplay.Expected.Elsewhere(_) => None
            calls.toVector ++ compared.toVector
          }
          val edges = database.transactor
            .read(sql"SELECT src, dst, kind FROM edges ORDER BY src, dst, kind".query[(String, String, String)].rows)
            .fold(problems => fail(problems.toString), identity)
          val assessed = database.transactor
            .read(sql"SELECT count(*)::int FROM assessments".query[Int].rows)
            .fold(problems => fail(problems.toString), _.headOption.getOrElse(0))
          (mismatches, edges, assessed)
        }
      }
    }

  private def served[A](database: Database)(
      use: (SyncBackend, Int, DiscoveryUpstream, () => Unit) -> A
  ): A =
    val library = LibraryOracleServer.settings
    val sources = LibraryOracleServer.stored(database)
    val upstream = DiscoveryUpstream()
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      LibraryOracleServer.bundled + DiscoveryUpstream.overrides,
      Vector(loopback),
      TestComposition.owner,
      upstreams = upstream.http,
      assessments = Some(AssessmentService(database.transactor, PostgresAssessmentRepository(), TestComposition.clock))
    ).serving(
      sources = sources,
      findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
      citations = CitationService(
        transactor = database.transactor,
        repository = PostgresEdgeRepository(),
        site = CitationService.Site(
          sources = sources,
          articles = Articles.none,
          depth = library.graph.depth,
          deepest = library.graph.maxDepth
        )
      )
    )
    val drain = () =>
      val _ = composition.retractions.drain()(using Granted.LibraryWrite(Principal.Local))
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try use(client, binding.port, upstream, drain)
      finally client.close()
    }

  test("master's discovery oracle is answered by next as master answered it, asking the upstreams as master asked"):
    val (mismatches, edges, assessed) = replayed
    assertEquals(mismatches.mkString("\n\n"), "")
    assertEquals(edges, Vector(("zqa_later", "zqa_cited", "cites")))
    assertEquals(assessed, 4)

  test("every step of discovery.txt is replayed alike, with master's status for a recorded reason, or named"):
    val counted = blocks
      .map(block => DiscoveryReplay.expected(block.name))
      .groupMapReduce {
        case DiscoveryReplay.Expected.Same          => "same"
        case DiscoveryReplay.Expected.Without(_, _) => "without"
        case DiscoveryReplay.Expected.SameStatus(_) => "status"
        case DiscoveryReplay.Expected.Elsewhere(_)  => "elsewhere"
      }(_ => 1)(_ + _)
    assertEquals(counted, DiscoveryReplay.counted)
