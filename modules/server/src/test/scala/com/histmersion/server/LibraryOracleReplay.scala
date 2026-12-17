package com.histmersion
package server

object LibraryOracleReplay:
  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case SameStatus(reason: String)
    case NotYet(reason: String)
    case Reworded(adjusted: String -> String, reason: String)
    case Refused(reason: String)

  final case class Call(tool: String, arguments: String)

  final case class Post(path: String, body: String)

  def posted(step: String): Option[Post] = step match
    case "edges resolve"                               => Some(Post(path = "/api/edges/resolve", body = ""))
    case query if query.startsWith("POST /api/query ") =>
      Some(Post(path = "/api/query", body = statement(query.stripPrefix("POST /api/query "))))
    case _ => None

  private def statement(sql: String): String =
    s"""{"sql":"${sql.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""

  def call(step: String): Option[Call] = step.split(" ", 3).toVector match
    case Vector("tool", "query") =>
      Some(
        Call(
          tool = "query",
          arguments = s"""{"body":${statement("SELECT citekey FROM sources ORDER BY citekey LIMIT 2")}}"""
        )
      )
    case Vector("tool", "query", "refused") =>
      Some(Call(tool = "query", arguments = s"""{"body":${statement("DROP TABLE sources")}}"""))
    case Vector("tool", "search", arguments) if arguments.contains("\"groupBy\":") =>
      Some(Call(tool = "histogram", arguments = grouped(arguments)))
    case Vector("tool", tool, arguments) if arguments.startsWith("{") =>
      Some(
        Call(
          tool = tool,
          arguments = arguments
            .replace("\"query\":", "\"q\":")
            .replace("\"kinds\":", "\"kind\":")
            .replace("\"tags\":", "\"tag\":")
            .replace("\"places\":", "\"place\":")
            .replace("\"periodStart\":", "\"from\":")
        )
      )
    case _ => None

  private def grouped(arguments: String): String =
    val defaults =
      Vector("\"depth\":" -> "\"depth\":1", "\"samples\":" -> "\"samples\":0").collect {
        case (name, default) if !arguments.contains(name) => default
      }
    val renamed = arguments.replace("\"groupBy\":", "\"by\":").stripSuffix("}")
    (renamed +: defaults).mkString(",") + "}"

  private def unnamed(header: String): String -> String = text =>
    text.linesIterator
      .map(line => if line.startsWith(header) then line.replaceFirst(" · [a-z0-9_]+$", "") else line)
      .mkString("\n")
      .replaceFirst("^_No references recorded for \\*\\*[a-z0-9_]+\\*\\*\\._", "_No references recorded._")

  private def tool(call: Call): Expected = call.tool match
    case "graph"                                        => Expected.Same
    case "passages" if call.arguments.contains("regex") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case "passages" if call.arguments.contains("zqnone") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case "passages"       => Expected.Same
    case "neighbors"      => Expected.Reworded(unnamed("### Sources"), renderedFromAnswer)
    case "contradictions" => Expected.Reworded(unnamed("### "), renderedFromAnswer)
    case "get_source" if call.arguments.contains("zqnone") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case "get_source"                                         => Expected.Same
    case "export_source" if call.arguments.contains("zqnone") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case "export_source" if call.arguments.contains("zqalpha1990_tell")      => Expected.Reworded(related, relatedEdges)
    case "export_source"                                                     => Expected.Same
    case "search" | "facets" | "geo_when" | "histogram" | "query" | "schema" => Expected.Same
    case "lint"                                                              => Expected.Same
    case _ => Expected.NotYet("the writes and the checks: M4")

  private def related: String -> String = text =>
    text.replaceFirst(
      "\nsuperseded_by: null\n",
      "\nsuperseded_by: null\nrelations:\n- kind: challenges\n  to: zqgamma1975_kings\n- kind: references\n" +
        "  to: zq_article\n- kind: references\n  to: zqbeta2001_cove\n"
    )

  private def relatedEdges: String =
    "a source note carries the outgoing edges no other field gives back, so export then seed is lossless " +
      "(migration.md §6, M8 S10, accepted, owner decision 2026-12-17)"

  private def renderedFromAnswer: String =
    "a tool's Markdown is rendered from the answer alone, which does not name the citekey asked (migration.md §6)"

  def counted: Map[String, Int] =
    Map("same" -> 144, "status" -> 17, "reworded" -> 9, "refused" -> 8)

  private def unlisted: Set[String] = Set("log_counts", "log_events", "log_writes", "bookmarks", "notes", "read_marks")

  def path(step: String): Option[String] = step match
    case "neighbors after resolve"      => Some("/api/neighbors/zqalpha1990_tell")
    case get if get.startsWith("GET /") => Some(get.stripPrefix("GET "))
    case _                              => None

  private def refused: Set[String] = Set(
    "/api/sources/zqalpha1990_tell/passages?q=%5B&regex=true",
    "/api/sources/zqalpha1990_tell/passages?q=",
    "/api/sources/zqnone2000_x/passages?q=x"
  )

  private def sourceRead(path: String): Expected =
    val citekey = path.stripPrefix("/api/sources/").takeWhile(character => character != '/' && character != '?')
    path.stripPrefix(s"/api/sources/$citekey") match
      case passages if passages.startsWith("/passages") && refused.contains(path) =>
        Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
      case passages if passages.startsWith("/passages") => Expected.Same
      case "/articles" if citekey == "zqnone2000_x"     =>
        Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
      case "/articles"                                => Expected.Same
      case "/lint"                                    => Expected.Same
      case "/export" if citekey == "zqalpha1990_tell" => Expected.Reworded(related, relatedEdges)
      case "/export"                                  => Expected.Same
      case "/view?section=nonsense"                   =>
        Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
      case view if view.startsWith("/view") => Expected.Same
      case _ if citekey == "zqnone2000_x"   =>
        Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
      case _ => Expected.Same

  private def search(step: String): Expected = step match
    case sources if sources.startsWith("GET /api/sources")               => Expected.Same
    case quick if quick.startsWith("GET /api/search")                    => Expected.Same
    case spots if spots.startsWith("GET /api/findings")                  => Expected.Same
    case geo if geo.startsWith("tool geo_when")                          => Expected.Same
    case unknown if unknown.startsWith("GET /api/facets?field=nonsense") =>
      Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
    case facets if facets.startsWith("GET /api/facets")                       => Expected.Same
    case unknown if unknown.startsWith("tool facets {\"field\":\"nonsense\"") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case facets if facets.startsWith("tool facets") => Expected.Same
    case refused
        if refused.startsWith("GET /api/aggregate") &&
          (refused.contains("nonsense") || refused.endsWith("&size=1")) =>
      Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
    case bars if bars.startsWith("GET /api/aggregate")                          => Expected.Same
    case unknown if unknown.startsWith("tool histogram {\"unit\":\"nonsense\"") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case bars if bars.startsWith("tool histogram")                              => Expected.Same
    case unknown if unknown.startsWith("tool search {\"groupBy\":\"nonsense\"") =>
      Expected.Refused("a refusal's text is next's problem (migration.md §6)")
    case grouped if grouped.startsWith("tool search") && grouped.contains("groupBy") => Expected.Same
    case brief if brief.startsWith("tool search") && brief.contains("verbose")       => Expected.Same
    case tool if tool.startsWith("tool search")                                      => Expected.Same
    case "tool query refused"                                                        =>
      Expected.Refused(
        "a refusal's text is next's problem, and master's appended the schema listing: the tool schema has it " +
          "(migration.md §6)"
      )
    case "tool query"                                                                => Expected.Same
    case query if answeredStatements.contains(query.stripPrefix("POST /api/query ")) => Expected.Same
    case query if query.startsWith("POST /api/query ")                               =>
      Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
    case schema if schema.startsWith("GET /api/schema") =>
      Expected.Reworded(
        OracleAnswer.withoutTables(unlisted),
        "the query role may not read the write log (log_counts, log_events, log_writes), and information_schema " +
          "lists only what it may read; master listed them as the application's role (migration.md §6)"
      )
    case _ => Expected.NotYet("facets, findings, the histogram and aggregate: S7")

  private def answeredStatements: Set[String] = Set(
    "SELECT citekey, year, status FROM sources ORDER BY citekey",
    "SELECT count(*) AS n, status FROM sources GROUP BY status ORDER BY status",
    "SELECT id, claim FROM findings ORDER BY id LIMIT 3"
  )

  def expected(file: String, step: String): Expected =
    (file, path(step)) match
      case ("search", _) => search(step)
      case (_, None)     => call(step).fold(Expected.NotYet("the writes and the checks: M4"))(tool)
      case (_, Some(source)) if source.startsWith("/api/sources/") => sourceRead(source)
      case _                                                       => Expected.Same
