package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import scala.util.Try
import scala.util.matching.Regex

object LibraryReferrersReplay:
  enum Step:
    case Rows(reason: String)
    case Sent(request: LibraryWrittenSteps.Request, expected: Expected)
    case Tool(arguments: String)
    case Skipped(reason: String)

  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case LibraryParts(reason: String)
    case SameStatus(reason: String)
    case Unread(reason: String)

  private def post(path: String, body: String): LibraryWrittenSteps.Request =
    LibraryWrittenSteps.Request(method = "POST", path = path, body = body)

  private def get(path: String): LibraryWrittenSteps.Request =
    LibraryWrittenSteps.Request(method = "GET", path = path, body = "")

  private def renaming: Regex = "\\(([^ ]+) → (.+)\\)$".r

  private def deleting: Regex = "^delete ([a-z0-9_]+): (.+)$".r

  private def renamed(step: String): Option[LibraryWrittenSteps.Request] =
    renaming.findFirstMatchIn(step).map(_.subgroups).collect { case List(from: String, to: String) =>
      post(path = s"/api/sources/$from/rename", body = s"""{"newCitekey":"$to"}""")
    }

  private def deleted(step: String): Option[LibraryWrittenSteps.Request] =
    deleting.findFirstMatchIn(step).map(_.subgroups).collect { case List(citekey: String, what: String) =>
      post(
        path = s"/api/sources/$citekey/delete",
        body = if what == "delete" then """{"apply":true}""" else """{"apply":false}"""
      )
    }

  private def referred: Expected =
    Expected.Without(
      Set("articles", "columns", "links"),
      "articles, their links and the other areas' columns follow a rename through their Source.Referrer: research " +
        "(M5), media (M7), catalogue (M6), automation (M9)"
    )

  private def refusal: Expected =
    Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")

  private def libraryOnly: Expected =
    Expected.LibraryParts(
      "blockers, coverage, mentions and the other areas' counts come from their Source.Referrer (M5–M9), " +
        "logEntry from the automation's log (M9); finding places are written by S6a's Placement (lane 2), which " +
        "master's patch ran again"
    )

  private def refusedRenames: Set[String] = Set("taken", "invalid", "not link-shaped", "unknown")

  def step(name: String): Step = name match
    case rows if rows.startsWith("rows ") => Step.Rows(unattributed)
    case refused
        if refused.startsWith("refused: ") && refusedRenames.exists(why => refused.startsWith(s"refused: $why (")) =>
      renamed(refused).fold(Step.Skipped(s"no request for '$refused'"))(Step.Sent(_, refusal))
    case rename if rename.startsWith("refused: ") || rename.startsWith("rename alpha") =>
      renamed(rename).fold(Step.Skipped(s"no request for '$rename'"))(Step.Sent(_, referred))
    case "GET /api/sources/zqalpha1990_tell?body=false (an old citekey)" =>
      Step.Sent(
        get("/api/sources/zqalpha1990_tell?body=false"),
        Expected.Without(
          LibraryOracleReplay.deferred,
          "formatting (checks, M4) and illustration (media, M7) come with their owners"
        )
      )
    case "GET /api/neighbors/zqalpha1990_tell (an old citekey)" =>
      Step.Sent(get("/api/neighbors/zqalpha1990_tell"), Expected.Same)
    case "GET /api/graph/zqalpha1990_tell?depth=1 (an old citekey)" =>
      Step.Sent(get("/api/graph/zqalpha1990_tell?depth=1"), Expected.Same)
    case "GET /api/source-aliases (an old citekey)" | "source aliases after" =>
      Step.Sent(get("/api/source-aliases"), Expected.Same)
    case "GET /api/resolve/zqalpha1990_tell (an old citekey)" =>
      Step.Skipped("the resolve view joins every domain's names")
    case "patch by the old citekey" =>
      Step.Sent(
        LibraryWrittenSteps.Request(
          method = "PATCH",
          path = "/api/sources/zqalpha1990_tell",
          body = """{"tags":{"add":["zq-renamed"]}}"""
        ),
        Expected.Unread("master's oracle recorded no answer for it")
      )
    case "tool rename_source" =>
      Step.Tool("""{"citekey":"zqbeta2001_cove","body":{"newCitekey":"zqbeta2001_harbour"}}""")
    case "rename back" =>
      renamed("rename back (zqalpha1991_walls → zqalpha1990_tell)").fold(Step.Skipped("no request for 'rename back'"))(
        Step.Sent(_, Expected.Unread("master's oracle recorded no answer"))
      )
    case "delete zqeps1999_cited: refused" =>
      Step.Skipped("its blockers are an article (research, M5) and an event (catalogue, M6): next would delete it")
    case "delete zqnone2000_x: unknown" =>
      deleted(name).fold(Step.Skipped(s"no request for '$name'"))(Step.Sent(_, refusal))
    case delete if delete.startsWith("delete ") =>
      deleted(delete).fold(Step.Skipped(s"no request for '$delete'"))(Step.Sent(_, libraryOnly))
    case "GET the deleted" => Step.Sent(get("/api/sources/zqdelta2010_gone"), refusal)
    case other             => Step.Skipped(s"no request for '$other'")

  def tables: Vector[String] =
    Vector(
      "sources",
      "source_aliases",
      "alias_tombstones",
      "findings",
      "edges",
      "unresolved_edges",
      "source_chunks",
      "tombstones"
    )

  def sections(rows: String): Map[String, String] =
    rows
      .split("\n(?=## )")
      .toVector
      .filter(_.startsWith("## "))
      .map(section => section.drop(3).takeWhile(_ != ' ') -> section.stripSuffix("\n"))
      .toMap

  private def creator: Regex = "\"creator\" : \\{[^}]*\\}, ".r

  private def libraryKinds: Set[String] = Set("{ \"kind\" : \"source\" }", "{ \"kind\" : \"finding\" }")

  def comparable(table: String, section: Option[String]): String =
    val rows = section.fold(Vector.empty[String])(_.linesIterator.drop(1).toVector)
    val kept = table match
      case "edges" | "unresolved_edges" => rows.map(row => creator.replaceAllIn(row, ""))
      case "tombstones"                 => rows.filter(libraryKinds.contains)
      case _                            => rows
    (s"## $table ${kept.size.toString} rows" +: kept.sorted).mkString("\n")

  def unattributed: String =
    "a write without createdBy records its edges as manual, master as unattributed with the surface " +
      "(migration.md §6, M9); the other areas' tombstones come with their rows' owners"

  private def otherParts: Set[String] =
    Set(
      "finding-places",
      "assets",
      "asset-links",
      "asset-links-to",
      "attestations",
      "attestations-of",
      "event-datings",
      "goal-links",
      "coverage-reasons"
    )

  private def libraryCounts: Set[String] = Set("blockers", "coverage", "mentions", "logEntry")

  def ofLibrary(answer: String): String =
    val (status, body) = answer.splitAt(4)
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption match
      case Some(Json.Obj(fields)) =>
        val kept = fields.fields.collect {
          case ("counts", Json.Arr(counts))                 => "counts" -> Json.Arr(counts.filterNot(ofAnother))
          case (key, value) if !libraryCounts.contains(key) => key -> value
        }
        status + OracleAnswer.laidOut(Json.Obj(JsonObject(kept)))
      case _ => answer

  private def ofAnother(count: Json): Boolean = count match
    case Json.Obj(fields) =>
      fields.fields.exists((key, value) => key == "part" && value.asString.exists(otherParts.contains))
    case _ => false

  def unreferred(text: String): String =
    text.linesIterator
      .filterNot(line =>
        line.startsWith("- articles rewritten") || line.startsWith("- `[[links]]` rewritten") ||
          line.startsWith("- other columns") || line.startsWith("  - ")
      )
      .mkString("\n")
