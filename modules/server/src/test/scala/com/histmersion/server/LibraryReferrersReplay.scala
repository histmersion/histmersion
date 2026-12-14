package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec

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
    case OwnedReferrers(reason: String)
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
    Expected.OwnedReferrers(
      "catalogue and automation columns follow through their owners; research and media referrer columns are compared"
    )

  private def research: String = "article_links.target"

  private def ownedColumns: Set[String] =
    Set(research, "asset_links.target_id (finding)", "asset_links.target_id (source)")

  def ownedReferences(answer: String): String =
    val (status, body) = answer.splitAt(4)
    def kept(json: Json): Json = json match
      case Json.Obj(fields) =>
        Json.Obj(JsonObject(fields.fields.map {
          case ("columns", Json.Arr(columns)) => "columns" -> Json.Arr(columns.filter(ownedColumn))
          case (key, value)                   => key -> kept(value)
        }))
      case other => other
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption
      .fold(answer)(parsed => status + OracleAnswer.laidOut(kept(parsed)))

  private def ownedColumn(column: Json): Boolean =
    column.asObject.flatMap(_("table")).flatMap(_.asString).exists(ownedColumns.contains)

  private def refusal: Expected =
    Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")

  private def libraryOnly: Expected =
    Expected.LibraryParts(
      "the other areas' blockers, mentions and counts come from their Source.Referrer (M6–M9), " +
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
      Step.Sent(
        post(path = "/api/sources/zqeps1999_cited/delete", body = """{"apply":true}"""),
        Expected.SameStatus(
          "research's article refuses it as master's did; the event's blocker is the catalogue's (M6), and a " +
            "refusal's body is next's problem (migration.md §6)"
        )
      )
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
      "tombstones",
      "articles",
      "article_links",
      "article_versions",
      "assets",
      "asset_links"
    )

  def sections(rows: String): Map[String, String] =
    rows
      .split("\n(?=## )")
      .toVector
      .filter(_.startsWith("## "))
      .map(section => section.drop(3).takeWhile(_ != ' ') -> section.stripSuffix("\n"))
      .toMap

  private def creator: Regex = "\"creator\" : \\{[^}]*\\}, ".r

  private def libraryKinds: Set[String] = Set(
    "{ \"kind\" : \"source\" }",
    "{ \"kind\" : \"finding\" }",
    "{ \"kind\" : \"asset\" }",
    "{ \"kind\" : \"asset-link\" }"
  )

  def comparable(table: String, section: String): String =
    val rows = section.linesIterator.drop(1).toVector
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
      "attestations",
      "attestations-of",
      "event-datings",
      "goal-links"
    )

  private def libraryCounts: Set[String] = Set("mentions", "logEntry")

  def ofLibrary(answer: String): String =
    val (status, body) = answer.splitAt(4)
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption match
      case Some(Json.Obj(fields)) =>
        val kept = fields.fields.collect {
          case ("counts", Json.Arr(counts))                 => "counts" -> Json.Arr(counts.filterNot(ofAnother))
          case ("blockers", Json.Arr(blockers))             => "blockers" -> Json.Arr(blockers.filter(byArticle))
          case (key, value) if !libraryCounts.contains(key) => key -> value
        }
        status + OracleAnswer.laidOut(Json.Obj(JsonObject(kept)))
      case _ => answer

  private def byArticle(blocker: Json): Boolean =
    blocker.asObject.flatMap(_("kind")).flatMap(_.asString).contains("article")

  private def ofAnother(count: Json): Boolean = count match
    case Json.Obj(fields) =>
      fields.fields.exists((key, value) => key == "part" && value.asString.exists(otherParts.contains))
    case _ => false

  def unreferred(text: String): String =
    text.linesIterator
      .filterNot(line => line.startsWith("  - ") && !ownedColumns.exists(column => line.startsWith(s"  - $column:")))
      .mkString("\n")
