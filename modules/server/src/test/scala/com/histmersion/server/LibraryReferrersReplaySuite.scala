package com.histmersion
package server

import domain.library.oracle.LibraryOracle
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

import scala.concurrent.duration.Duration

final class LibraryReferrersReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def answers: OracleAnswer = OracleAnswer(OracleAnswer.names(LibraryOracle.resource("names.tsv")))

  private def blocks: Vector[OracleAnswer.Block] = OracleAnswer.blocks(LibraryOracle.resource("referrers.txt"))

  private def projected(table: String): Frag = table match
    case "sources" =>
      sql"SELECT to_jsonb(x)::text FROM (SELECT citekey, title, year, status, tags, notes, summary, calibre_id FROM sources) x"
    case "source_aliases"   => sql"SELECT to_jsonb(x)::text FROM (SELECT * FROM source_aliases) x"
    case "alias_tombstones" => sql"SELECT to_jsonb(x)::text FROM (SELECT alias FROM alias_tombstones) x"
    case "findings"         => sql"SELECT to_jsonb(x)::text FROM (SELECT id, citekey, claim, tags FROM findings) x"
    case "edges"            => sql"SELECT to_jsonb(x)::text FROM (SELECT * FROM edges) x"
    case "unresolved_edges" => sql"SELECT to_jsonb(x)::text FROM (SELECT * FROM unresolved_edges) x"
    case "source_chunks"    => sql"SELECT to_jsonb(x)::text FROM (SELECT citekey, ord, heading FROM source_chunks) x"
    case "articles"         =>
      sql"SELECT to_jsonb(x)::text FROM (SELECT slug, body, summary, coverage_reasons FROM articles) x"
    case "article_links"    => sql"SELECT to_jsonb(x)::text FROM (SELECT * FROM article_links) x"
    case "article_versions" => sql"SELECT to_jsonb(x)::text FROM (SELECT slug, body FROM article_versions) x"
    case "assets"           => sql"SELECT to_jsonb(x)::text FROM (SELECT citekey, name FROM assets) x"
    case "asset_links"      =>
      sql"SELECT to_jsonb(x)::text FROM (SELECT citekey, asset_name, relation, target_type, target_id FROM asset_links) x"
    case _ => sql"SELECT to_jsonb(x)::text FROM (SELECT kind FROM tombstones) x"

  private def dumped(database: Database): Map[String, String] =
    LibraryReferrersReplay.tables.map { table =>
      val found = database.transactor
        .read(projected(table).query[String].rows)
        .fold(problems => fail(problems.toString), identity)
      val lines = found
        .map(row =>
          answers
            .tool(OracleAnswer.laidOut(OracleAnswer.sorted(readFromString(row)(using JsonCodec.jsonValueCodec))))
            .linesIterator
            .map(_.trim)
            .mkString(" ")
        )
        .sorted
      table -> (s"## $table ${lines.size.toString} rows" +: lines).mkString("\n")
    }.toMap

  private def sent(backend: SyncBackend, port: Int, request: LibraryWrittenSteps.Request): String =
    val answer = basicRequest
      .method(Method(request.method), Uri.unsafeParse(s"http://127.0.0.1:$port${request.path}"))
      .header("Content-Type", "application/json")
      .body(request.body)
      .send(backend)
    answers.of(answer.code.code, answer.body.merge)

  private def called(backend: SyncBackend, port: Int, arguments: String): String =
    val request =
      s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"rename_source","arguments":$arguments}}"""
    val body = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
      .header("Content-Type", "application/json")
      .body(request)
      .send(backend)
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

  private def compared(block: OracleAnswer.Block, ours: String, expected: LibraryReferrersReplay.Expected) =
    expected match
      case LibraryReferrersReplay.Expected.Same =>
        Option.when(ours != block.answer)(s"${block.name}\n--- master\n${block.answer}\n--- next\n$ours")
      case LibraryReferrersReplay.Expected.Without(fields, _) =>
        val master = LibraryWrittenReplay.trimmed(block.answer, fields)
        val next = LibraryWrittenReplay.trimmed(ours, fields)
        Option.when(next != master)(s"${block.name}\n--- master, trimmed\n$master\n--- next, trimmed\n$next")
      case LibraryReferrersReplay.Expected.OwnedReferrers(_) =>
        val master = LibraryReferrersReplay.ownedReferences(block.answer)
        val next = LibraryReferrersReplay.ownedReferences(ours)
        Option.when(next != master)(s"${block.name}\n--- master, research and media\n$master\n--- next\n$next")
      case LibraryReferrersReplay.Expected.LibraryParts(_) =>
        val master = LibraryReferrersReplay.ofLibrary(block.answer)
        val next = LibraryReferrersReplay.ofLibrary(ours)
        Option.when(next != master)(s"${block.name}\n--- master, the library's\n$master\n--- next\n$next")
      case LibraryReferrersReplay.Expected.SameStatus(_) =>
        Option.when(ours.take(4) != block.answer.take(4))(
          s"${block.name}: master answered ${block.answer.take(3)}, next ${ours.take(3)}"
        )
      case LibraryReferrersReplay.Expected.Unread(_) => None

  private def replayed: Vector[String] =
    TestDatabase.scratch("referrersreplay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-referrers-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "referrersreplay", script = LibraryOracle.resource("fixture-referrers.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          blocks.flatMap { block =>
            LibraryReferrersReplay.step(block.name) match
              case LibraryReferrersReplay.Step.Rows(_) =>
                val ours = dumped(database)
                val master = LibraryReferrersReplay.sections(block.answer)
                LibraryReferrersReplay.tables.flatMap { table =>
                  val theirs = LibraryReferrersReplay.comparable(table = table, section = master.get(table))
                  val mine = LibraryReferrersReplay.comparable(table = table, section = ours.get(table))
                  Option.when(theirs != mine)(s"${block.name}: $table\n--- master\n$theirs\n--- next\n$mine")
                }
              case LibraryReferrersReplay.Step.Sent(request, expected) =>
                compared(block, sent(client, port, request), expected).toVector
              case LibraryReferrersReplay.Step.Tool(arguments) =>
                val ours = LibraryReferrersReplay.unreferred(called(client, port, arguments))
                val master = LibraryReferrersReplay.unreferred(block.answer)
                Option.when(ours != master)(s"${block.name}\n--- master\n$master\n--- next\n$ours").toVector
              case LibraryReferrersReplay.Step.Skipped(_) => Vector.empty
          }
        }
      }
    }

  test("master's renames and deletes in referrers.txt are answered by next as master answered them, over HTTP"):
    assertEquals(replayed.mkString("\n\n"), "")

  test("every step of referrers.txt is replayed, or names why not"):
    val skipped = blocks.map(_.name).filter { name =>
      LibraryReferrersReplay.step(name) match
        case LibraryReferrersReplay.Step.Skipped(_) => true
        case LibraryReferrersReplay.Step.Rows(_) | LibraryReferrersReplay.Step.Sent(_, _) |
            LibraryReferrersReplay.Step.Tool(_) =>
          false
    }
    assertEquals(skipped, Vector("GET /api/resolve/zqalpha1990_tell (an old citekey)"))
