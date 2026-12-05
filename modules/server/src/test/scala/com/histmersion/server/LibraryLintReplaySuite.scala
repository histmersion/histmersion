package com.histmersion.server

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.api.library.checks.Check as WireCheck
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.checks.{CheckControllers, CheckService, PostgresCheckRepository}
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.domain.library.formatting.MarkdownParser
import com.histmersion.util.database.{Database, Instance, TestDatabase}
import com.histmersion.util.database.Sql.{rows, written}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import munit.FunSuite
import scala.concurrent.duration.Duration
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

final class LibraryLintReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def file: String = LibraryOracle.resource("lint.txt")

  private def sections: Map[String, String] =
    file
      .split("\n(?=# )")
      .toVector
      .map { section =>
        val (heading, rest) = section.span(_ != '\n')
        heading.stripPrefix("# ") -> rest.drop(1)
      }
      .toMap

  private def library: Set[String] = WireCheck.Rule.values.map(rule => wireWord(rule)).toSet

  private def wireWord(rule: WireCheck.Rule): String =
    writeToString(rule).stripPrefix("\"").stripSuffix("\"")

  private def notYet: Map[String, String] = Map(
    "finding-geocode" -> "the places' rules over findings (catalogue, S6a/M6) through M8's runner",
    "finding-unplaced" -> "the places' rules over findings (catalogue, S6a/M6) through M8's runner",
    "finding-placeholder" -> "the places' rules over findings (catalogue, S6a/M6) through M8's runner",
    "place-kind" -> "the places' own rules (catalogue, M6)",
    "place-grid-point" -> "the places' own rules (catalogue, M6)",
    "place-imported-point-area" -> "the places' own rules (catalogue, M6)",
    "dangling-article-links" -> "research's rules (M5)",
    "article-filler" -> "research's rules (M5)",
    "article-uncited-paragraph" -> "research's rules (M5)",
    "article-thin-summary" -> "research's rules (M5)",
    "article-critique-pairing" -> "research's rules (M5)",
    "article-markdown" -> "research's rules (M5)",
    "media-licence" -> "media's rule (M7)",
    "event-correction-conflict" -> "the events' rule (catalogue, M6)"
  )

  private def parsed(text: String): Json =
    readFromString(text)(using JsonCodec.jsonValueCodec)

  private def laid(json: Json): String = OracleAnswer.laidOut(OracleAnswer.sorted(json))

  private def field(json: Json, key: String): Option[Json] = json.asObject.flatMap(_(key))

  private def masterRules(answer: String): Vector[Json] =
    field(parsed(answer.stripPrefix("200 ")), "rules").flatMap(_.asArray).fold(Vector.empty)(_.toVector)

  private def word(rule: Json): Option[String] = field(rule, "rule").flatMap(_.asString)

  private def named(database: Database): Map[String, String] =
    database.transactor
      .read(
        sql"""SELECT uid::text, 'source:' || citekey FROM sources
              UNION ALL SELECT uid::text, 'finding:' || id FROM findings
              UNION ALL SELECT DISTINCT origin::text, 'instance:checks' FROM sources"""
          .query[(String, String)]
          .rows
      )
      .fold(problems => fail(problems.toString), _.toMap)

  private def sent(backend: SyncBackend, port: Int, request: LibraryWrittenSteps.Request): (Int, String) =
    val answer = basicRequest
      .method(Method(request.method), Uri.unsafeParse(s"http://127.0.0.1:$port${request.path}"))
      .header("Content-Type", "application/json")
      .body(request.body)
      .send(backend)
    (answer.code.code, answer.body.merge)

  private def controllers(database: Database): CheckControllers =
    CheckControllers(
      CheckService(
        transactor = database.transactor,
        repository = PostgresCheckRepository(),
        site = CheckService.Site(
          sources = LibraryOracleServer.stored(database),
          suggestions = LibraryOracleServer.checks.suggestions,
          budget = LibraryOracleServer.settings.reindexChars,
          parser = MarkdownParser.tables
        )
      )
    )

  private def reported(checks: CheckControllers, answers: OracleAnswer, master: String): Vector[String] =
    val ours = checks
      .reports(WireCheck.Limit(50))
      .fold(problems => fail(problems.toString), identity)
      .map(check => answers.tool(laid(parsed(writeToString(check)))))
    val theirs = masterRules(master).filter(rule => word(rule).exists(library.contains)).map(laid)
    val unread = masterRules(master).flatMap(word).filterNot(library.contains).filterNot(notYet.contains)
    unread.map(rule => s"master's rule $rule is neither the library's nor recorded as not yet") ++
      Option.when(ours != theirs)(s"--- master\n${theirs.mkString("\n")}\n--- next\n${ours.mkString("\n")}").toVector

  private def fixed(checks: CheckControllers, master: String): Option[String] =
    val ours =
      checks.fix(using Granted.LibraryWrite(Principal.Local)).fold(problems => fail(problems.toString), identity)
    val kept = Set("applied", "edgesResolved", "sourcesReindexed", "chunksWritten", "remaining")
    val theirs = parsed(master.stripPrefix("200 ")) match
      case Json.Obj(fields) =>
        Json.Obj(
          JsonObject(
            fields.fields
              .filter((key, _) => kept.contains(key))
              .map {
                case ("applied", Json.Arr(lines)) =>
                  "applied" -> Json.Arr(
                    lines.filter(line =>
                      line.asString.exists(text => text.startsWith("resolve-edges:") || text.startsWith("reindex:"))
                    )
                  )
                case other => other
              }
          )
        )
      case other => other
    val mine = laid(parsed(writeToString(ours)))
    Option.when(mine != laid(theirs))(s"the safe fixes\n--- master\n${laid(theirs)}\n--- next\n$mine")

  private def projected(table: String): Frag = table match
    case "source_chunks" => sql"SELECT to_jsonb(x)::text FROM (SELECT citekey, ord, heading FROM source_chunks) x"
    case "edges"         => sql"SELECT to_jsonb(x)::text FROM (SELECT src, dst, kind, created_at FROM edges) x"
    case _               => sql"SELECT to_jsonb(x)::text FROM (SELECT src, dst, kind FROM unresolved_edges) x"

  private def tables: Vector[String] = Vector("source_chunks", "edges", "unresolved_edges")

  private def uncompared: Map[String, String] = Map(
    "creator" -> "a REST write's creator without createdBy, and the stored creator's shape: M9's attribution (§6)",
    "sources" -> "the puts' rows, compared by written.txt's replay; no check writes a source",
    "findings" -> "moved and placed by the places' named fixes (catalogue, S6a/M6)",
    "finding_places" -> "the places' named fixes (catalogue, S6a/M6)",
    "source_identifiers" -> "the identifiers' table: ingest (W6a) and the exchange (M8)",
    "source_aliases" -> "renames (W3), none in this file",
    "assessments" -> "acquisition (A1)",
    "tombstones" -> "deletes (W3), none in this file",
    "uid_aliases" -> "renames (W3), none in this file",
    "queue_items" -> "the work lists (automation, M9)"
  )

  private def dumped(database: Database, answers: OracleAnswer, table: String): String =
    val found =
      database.transactor.read(projected(table).query[String].rows).fold(problems => fail(problems.toString), identity)
    val lines = found.map(row => answers.tool(laid(parsed(row))).linesIterator.map(_.trim).mkString(" ")).sorted
    (s"## $table ${lines.size.toString} rows" +: lines).mkString("\n")

  private def masterRows(table: String): Option[String] =
    sections("the rows")
      .split("\n(?=## )")
      .find(_.startsWith(s"## $table "))
      .map { section =>
        val (heading, rows) = section.stripSuffix("\n").linesIterator.toVector.splitAt(1)
        (heading ++ rows.map(row => laid(uncredited(parsed(row))).linesIterator.map(_.trim).mkString(" ")).sorted)
          .mkString("\n")
      }

  private def uncredited(row: Json): Json = row match
    case Json.Obj(fields) => Json.Obj(JsonObject(fields.fields.filterNot((key, _) => key == "creator")))
    case other            => other

  private def replayed: Vector[String] =
    TestDatabase.scratch("l1formatlintreplay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-lint-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        LibraryOracleServer.served(database) { (client, port) =>
          val collection = OracleAnswer.blocks(sections("the collection"))
          val puts = collection.flatMap { block =>
            LibraryLintSteps.request(block.name).flatMap { request =>
              val (status, body) = sent(client, port, request)
              val ours = LibraryWrittenReplay.trimmed(OracleAnswer(named(database)).of(status, body), dropped)
              val theirs = LibraryWrittenReplay.trimmed(block.answer, dropped)
              Option.when(ours != theirs)(s"${block.name}\n--- master, trimmed\n$theirs\n--- next\n$ours")
            }
          }
          val _ = database.transactor.write(
            Right(
              sql"""UPDATE sources SET sha256 = 'aa' || repeat('0', 62)
                     WHERE citekey IN ('zxg2007_doia', 'zxh2008_doib')""".update.written +
                sql"DELETE FROM source_chunks WHERE citekey = $unchunked".update.written
            )
          )
          val answers = OracleAnswer(named(database))
          val checks = controllers(database)
          val before = collection
            .find(_.name == "every rule")
            .fold(Vector("lint.txt has no step \"every rule\""))(every =>
              reported(checks, answers, every.answer).map(problem => s"every rule: $problem")
            )
          val fixes = fixed(checks, sections("the safe fixes")).toVector
          val after = reported(checks, answers, sections("every rule after")).map(p => s"every rule after: $p")
          val rows = tables.flatMap { table =>
            val ours = dumped(database, answers, table)
            Option.when(!masterRows(table).contains(ours))(
              s"rows of $table\n--- master\n${masterRows(table).mkString}\n--- next\n$ours"
            )
          }
          puts ++ before ++ fixes ++ after ++ rows
        }
      }
    }

  private def dropped: Set[String] = Set("formatting", "illustration", "creator", "uid")

  private def unchunked: String = Vector("zxi2009", "stale").mkString("_")

  test("master's lint.txt: the library's rules report and fix the collection as master's did"):
    assertEquals(replayed.mkString("\n\n"), "")

  test("every step and section of lint.txt is replayed, or names why not"):
    val collection = OracleAnswer.blocks(sections("the collection")).map(_.name)
    assertEquals(
      collection.filterNot(name => LibraryLintSteps.request(name).isDefined || name == "every rule"),
      Vector("places import sites", "places import regions")
    )
    assertEquals(
      sections("the rows").linesIterator.filter(_.startsWith("## ")).map(_.split(" ")(1)).toSet,
      tables.toSet ++ uncompared.keySet - "creator"
    )
    assertEquals(
      sections.keySet,
      Set(
        "the collection",
        "the safe fixes",
        "finding-geocode: the report, the fix named, the report again",
        "finding-unplaced: the report, the fix named, the report again",
        "finding-placeholder: the report, the fix named, the report again",
        "every rule after",
        "the rows"
      )
    )
