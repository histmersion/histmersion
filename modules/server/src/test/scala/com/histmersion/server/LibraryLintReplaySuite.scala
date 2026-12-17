package com.histmersion
package server

import domain.library.oracle.LibraryOracle
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.duration.Duration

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

  private def namedRules: Vector[String] = Vector("finding-geocode", "finding-unplaced", "finding-placeholder")

  private def recordedAnswers(section: String): Vector[String] =
    section.split("\n(?=\\d{3} )").toVector.map(_.stripSuffix("\n"))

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
    transcript += ((s"${request.method} ${request.path}", answer.code.code, answer.body.merge))
    (answer.code.code, answer.body.merge)

  private val transcript = ArrayBuffer.empty[(String, Int, String)]

  private def served(backend: SyncBackend, port: Int, method: Method, path: String): (Int, String) =
    val answer = basicRequest.method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path")).send(backend)
    transcript += ((s"${method.method} $path", answer.code.code, answer.body.merge))
    (answer.code.code, answer.body.merge)

  private def rendered(heading: String, answers: OracleAnswer, exchanges: Vector[(Int, String)]): String =
    (heading +: exchanges.map((status, body) => s"${status.toString} ${answers.tool(laid(parsed(body)))}"))
      .mkString("", "\n", "\n")

  private def heard(asked: String): Vector[(Int, String)] =
    transcript.toVector.collect { case (request, status, body) if request == asked => (status, body) }

  private def credited(answers: OracleAnswer): Vector[String] =
    val reports = heard("GET /api/lint")
    val fixes = heard("POST /api/lint/fix")
    val imports = Vector("site" -> "== places import sites", "region" -> "== places import regions")
    val sections =
      imports.map((kind, heading) =>
        heading -> rendered(heading, answers, heard(s"POST /api/places/import?kind=$kind"))
      ) ++
        Vector(
          "== every rule" -> rendered("== every rule", answers, reports.take(1)),
          "# the safe fixes" -> rendered("# the safe fixes", answers, fixes.take(1)),
          "# every rule after" -> rendered("# every rule after", answers, reports.drop(1).take(1))
        ) ++ namedRules.map { rule =>
          val heading = s"# $rule: the report, the fix named, the report again"
          val report = heard(s"GET /api/lint?rule=$rule")
          val fix = heard(s"POST /api/lint/fix?rule=$rule")
          heading -> rendered(heading, answers, report.take(1) ++ fix ++ report.drop(1))
        }
    sections.flatMap((heading, text) =>
      DataOracle.replaySection(answer = "library/lint.txt", heading = heading, actual = text).left.toOption
    )

  private def reported(
      backend: SyncBackend,
      port: Int,
      answers: OracleAnswer,
      master: String,
      path: String = "/api/lint"
  ): Vector[String] =
    val (status, body) = served(backend, port, Method.GET, path)
    val ours = field(parsed(body), "rules").flatMap(_.asArray).fold(Vector.empty)(_.toVector)
    val names = ours.flatMap(word).toSet
    val theirs = masterRules(master).filter(rule => word(rule).exists(names.contains)).map(laid)
    val unread = masterRules(master).flatMap(word).filterNot(names.contains)
    val mine = ours.map(rule => answers.tool(laid(rule)))
    Option.when(status != 200)(s"GET $path answered $status: $body").toVector ++
      unread.map(rule => s"master's rule $rule is not served") ++
      Option.when(mine != theirs)(s"--- master\n${theirs.mkString("\n")}\n--- next\n${mine.mkString("\n")}").toVector

  private def namedFix(backend: SyncBackend, port: Int, answers: OracleAnswer, rule: String): Vector[String] =
    val recorded = recordedAnswers(sections(s"$rule: the report, the fix named, the report again"))
    recorded match
      case Vector(before, fix, after) =>
        reported(backend, port, answers, master = before, path = s"/api/lint?rule=$rule")
          .map(p => s"$rule before: $p") ++
          fixed(backend, port, master = fix, path = s"/api/lint/fix?rule=$rule")
            .map(p => s"$rule fix: $p")
            .toVector ++
          reported(backend, port, answers, master = after, path = s"/api/lint?rule=$rule")
            .map(p => s"$rule after: $p")
      case other => Vector(s"$rule: lint.txt records ${other.size.toString} answers, not three")

  private def fixed(backend: SyncBackend, port: Int, master: String, path: String = "/api/lint/fix"): Option[String] =
    val (status, body) = served(backend, port, Method.POST, path)
    val mine = laid(parsed(body))
    val theirs = laid(parsed(master.stripPrefix("200 ")))
    Option.when(status != 200 || mine != theirs)(s"the safe fixes ($status)\n--- master\n$theirs\n--- next\n$mine")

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
        LibraryOracleServer.served(database, LibraryOracleServer.Places.Stored) { (client, port) =>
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
          val before = collection
            .find(_.name == "every rule")
            .fold(Vector("lint.txt has no step \"every rule\""))(every =>
              reported(client, port, answers, master = every.answer).map(problem => s"every rule: $problem")
            )
          val fixes = fixed(client, port, master = sections("the safe fixes")).toVector
          val idle = DataOracle.resource("data/lint.txt").split("# the safe fixes on a copy\n").last
          val again =
            fixed(client, port, master = idle).map(problem => s"the safe fixes again change nothing: $problem")
          val fixedByName = namedRules.flatMap(rule => namedFix(client, port, answers, rule))
          val after =
            reported(client, port, answers, master = sections("every rule after")).map(p => s"every rule after: $p")
          val rows = tables.flatMap { table =>
            val ours = dumped(database, answers, table)
            Option.when(!masterRows(table).contains(ours))(
              s"rows of $table\n--- master\n${masterRows(table).mkString}\n--- next\n$ours"
            )
          }
          puts ++ before ++ fixes ++ again.toVector ++ fixedByName ++ after ++ rows ++ credited(answers)
        }
      }
    }

  private def dropped: Set[String] = Set("creator", "uid")

  private def unchunked: String = Vector("zxi2009", "stale").mkString("_")

  test("master's lint.txt: the library's rules report and fix the collection as master's did"):
    assertEquals(replayed.mkString("\n\n"), "")

  test("every step and section of lint.txt is replayed, or names why not"):
    val collection = OracleAnswer.blocks(sections("the collection")).map(_.name)
    assertEquals(
      collection.filterNot(name => LibraryLintSteps.request(name).isDefined || name == "every rule"),
      Vector.empty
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

object LibraryLintReplaySuite:
  def credited(heading: String): Boolean = Set(
    "== places import sites",
    "== places import regions",
    "== every rule",
    "# the safe fixes",
    "# finding-geocode: the report, the fix named, the report again",
    "# finding-unplaced: the report, the fix named, the report again",
    "# finding-placeholder: the report, the fix named, the report again",
    "# every rule after"
  ).contains(heading)
