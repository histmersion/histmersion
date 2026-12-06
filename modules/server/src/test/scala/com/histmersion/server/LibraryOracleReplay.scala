package com.histmersion.server

object LibraryOracleReplay:
  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case SameStatus(reason: String)
    case NotYet(reason: String)

  def counted: Map[String, Int] = Map("same" -> 21, "without" -> 2, "status" -> 4, "not yet" -> 151)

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
      case "/articles"                      => Expected.NotYet("the articles that cite a source: research, M5")
      case "/lint"                          => Expected.NotYet("a source's lint: the checks, M4")
      case "/export"                        => Expected.NotYet("S2: a source's export")
      case view if view.startsWith("/view") => Expected.NotYet("S2: a source's view, its Markdown after lane 2's #296")
      case _ if citekey == "zqnone2000_x"   =>
        Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
      case _ =>
        Expected.Without(deferred, "formatting (checks, M4) and illustration (media, M7) come with their owners")

  def deferred: Set[String] = Set("formatting", "illustration")

  def expected(file: String, step: String): Expected =
    (file, path(step)) match
      case ("search", _) => Expected.NotYet("search and its aggregates: lane 2, S5–S7")
      case (_, None)     => Expected.NotYet("MCP: lane 2's projection")
      case (_, Some(source)) if source.startsWith("/api/sources/")   => sourceRead(source)
      case (_, Some(resolve)) if resolve.startsWith("/api/resolve/") =>
        Expected.NotYet("the resolve view joins every domain's names")
      case _ => Expected.Same
