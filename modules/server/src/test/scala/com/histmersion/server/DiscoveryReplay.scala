package com.histmersion
package server

import sttp.client4.SyncBackend

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object DiscoveryReplay:
  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case SameStatus(reason: String)
    case Elsewhere(reason: String)

  def expected(step: String): Expected = step match
    case put if put.startsWith("put ") =>
      Expected.Without(
        Set("illustration", "creator", "uid"),
        "as written.txt's puts: illustration is media's (M7), a REST write's creator M9's attribution, uid named by " +
          "master after later renames"
      )
    case "discover (blank)" | "meta zqa_nodoi" | "meta zqa_missing" | "meta 10.5555/zq.unknown" | "refs zqa_nodoi" |
        "assess zqa_nodoi" | "assess (bad id)" =>
      Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
    case "mcp discover (nothing)" | "mcp assess (nothing)" =>
      Expected.Elsewhere(
        "master's discover and assess tools took one of several arguments; next has one tool per operation " +
          "(discover, work_meta, wikirefs; assess, retractions), each refusing a missing argument by its schema"
      )
    case _ => Expected.Same

  def counted: Map[String, Int] = Map("without" -> 5, "status" -> 7, "elsewhere" -> 2, "same" -> 26)

  private def encoded(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)

  def step(
      client: SyncBackend,
      port: Int,
      sent: (SyncBackend, Int, String, String, String) -> String,
      tool: (SyncBackend, Int, String, String) -> String,
      put: (String, Int, String, Option[String], String) -> String,
      drain: () => Unit
  ): String => String =
    def get(path: String): String = sent(client, port, "GET", path, "")
    def post(path: String, body: String): String = sent(client, port, "POST", path, body)
    def call(name: String, arguments: String): String = tool(client, port, name, arguments)
    def written(citekey: String, body: String): String = sent(client, port, "PUT", s"/api/sources/$citekey", body)
    {
      case "put zqa_cited (holds 10.5555/zq.cited)" =>
        written(
          citekey = "zqa_cited",
          body = put("The harbour at Zqcove", 2001, "Bo Zqwriter", Some("10.5555/zq.cited"), "current")
        )
      case "put zqa_ref (holds 10.5555/zq.ref1)" =>
        written(
          citekey = "zqa_ref",
          body = put("Copper of Zqisles", 1995, "Cy Zqmaker", Some("10.5555/zq.ref1"), "unassessed")
        )
      case "put zqa_retracted (holds 10.5555/zq.retracted, contested)" =>
        written(
          citekey = "zqa_retracted",
          body = put("A retracted claim about Zqtell", 2012, "Ed Zqfalse", Some("10.5555/zq.retracted"), "contested")
        )
      case "put zqa_later (holds 10.5555/zq.later)" =>
        written(
          citekey = "zqa_later",
          body = put("A later reply on Zqtell", 2024, "Gus Zqlater", Some("10.5555/zq.later"), "current")
        )
      case "put zqa_nodoi (no DOI)" =>
        written(citekey = "zqa_nodoi", body = put("Undated notes", 1990, "Jo Zqnotes", None, "current"))
      case "discover tin" => get(s"/api/acquire/discover?q=${encoded("zq tin")}")
      case "discover tin --not-in-db --since 2010 --sort cited --limit 2" =>
        get(s"/api/acquire/discover?q=${encoded("zq tin")}&notInDb=true&since=2010&sort=cited&limit=2")
      case "discover (blank)"                      => get(s"/api/acquire/discover?q=${encoded("  ")}")
      case "meta 10.5555/zq.open"                  => get(s"/api/acquire/meta?id=${encoded("10.5555/zq.open")}")
      case "meta https://doi.org/10.5555/ZQ.CITED" =>
        get(s"/api/acquire/meta?id=${encoded("https://doi.org/10.5555/ZQ.CITED")}")
      case "meta arxiv:2101.00001"   => get(s"/api/acquire/meta?id=${encoded("arxiv:2101.00001")}")
      case "meta zqa_cited"          => get("/api/acquire/meta?id=zqa_cited")
      case "meta zqa_nodoi"          => get("/api/acquire/meta?id=zqa_nodoi")
      case "meta zqa_missing"        => get("/api/acquire/meta?id=zqa_missing")
      case "meta 10.5555/zq.unknown" => get(s"/api/acquire/meta?id=${encoded("10.5555/zq.unknown")}")
      case "wikirefs" => get(s"/api/acquire/wikirefs?url=${encoded("https://en.wikipedia.org/wiki/Zqland")}")
      case "wikirefs (not an article)" => get(s"/api/acquire/wikirefs?url=${encoded("https://en.wikipedia.org/")}")
      case "refs 10.5555/zq.open (not held)" => post(path = "/api/acquire/refs", body = """{"id":"10.5555/zq.open"}""")
      case "refs zqa_nodoi"                  => post(path = "/api/acquire/refs", body = """{"id":"zqa_nodoi"}""")
      case "followups zqa_cited"             => post(path = "/api/acquire/followups", body = """{"id":"zqa_cited"}""")
      case "followups zqa_cited --apply --since 2020 --limit 5" =>
        post(path = "/api/acquire/followups", body = """{"id":"zqa_cited","since":2020,"limit":5,"apply":true}""")
      case "retractions (before)"                              => get("/api/acquire/retractions")
      case "retractions update, and the mirror once refreshed" =>
        val started = post(path = "/api/acquire/retractions", body = "")
        drain()
        s"$started\n${get("/api/acquire/retractions")}"
      case "assess zqa_ref"         => post(path = "/api/acquire/assess", body = """{"id":"zqa_ref"}""")
      case "assess zqa_ref --apply" => post(path = "/api/acquire/assess", body = """{"id":"zqa_ref","apply":true}""")
      case "assess zqa_cited --apply (a status kept)" =>
        post(path = "/api/acquire/assess", body = """{"id":"zqa_cited","apply":true}""")
      case "assess zqa_cited --apply --force-status" =>
        post(path = "/api/acquire/assess", body = """{"id":"zqa_cited","apply":true,"forceStatus":true}""")
      case "assess zqa_retracted --apply (a retraction is always written)" =>
        post(path = "/api/acquire/assess", body = """{"id":"zqa_retracted","apply":true}""")
      case "assess 10.5555/zq.closed (not held)" =>
        post(path = "/api/acquire/assess", body = """{"id":"10.5555/zq.closed"}""")
      case "assess zqa_nodoi"          => post(path = "/api/acquire/assess", body = """{"id":"zqa_nodoi"}""")
      case "assess (bad id)"           => post(path = "/api/acquire/assess", body = """{"id":"not an id!"}""")
      case "mcp discover query"        => call(name = "discover", arguments = """{"q":"zq tin","notInDb":"true"}""")
      case "mcp discover doi"          => call(name = "work_meta", arguments = """{"id":"10.5555/zq.cited"}""")
      case "mcp discover wikipediaUrl" =>
        call(name = "wikirefs", arguments = """{"url":"https://en.wikipedia.org/wiki/Zqland"}""")
      case "mcp refs"                     => call(name = "refs", arguments = """{"body":{"id":"zqa_cited"}}""")
      case "mcp assess"                   => call(name = "assess", arguments = """{"body":{"id":"zqa_later"}}""")
      case "mcp assess retractionsStatus" => call(name = "retractions", arguments = "{}")
      case "mcp followups"                => call(name = "followups", arguments = """{"body":{"id":"zqa_cited"}}""")
      case _                              => ""
    }
