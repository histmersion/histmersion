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
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.net.{URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets

final class DiscoveryRoutesSuite extends FunSuite:
  import DiscoveryRoutesSuite.*

  private def shown(json: Json): String = writeToString(json)
  private def at(json: Json, path: String*): Json =
    path.foldLeft(json)((inside, name) =>
      inside.asObject.flatMap(_(name)).getOrElse(fail(s"no field $name in ${shown(json)}"))
    )
  private def text(json: Json, path: String*): String =
    at(json, path*).asString.getOrElse(fail(s"not text: ${shown(json)}"))
  private def optional(json: Json, path: String*): Option[String] = at(json, path*).asString
  private def number(json: Json, path: String*): Long =
    at(json, path*).asNumber.flatMap(_.toLong).getOrElse(fail(s"not a number: ${shown(json)}"))
  private def flag(json: Json, path: String*): Boolean =
    at(json, path*).asBoolean.getOrElse(fail(s"not a flag: ${shown(json)}"))
  private def list(json: Json, path: String*): Vector[Json] =
    at(json, path*).asArray.map(_.toVector).getOrElse(fail(s"not a list: ${shown(json)}"))
  private def texts(json: Json, path: String*): Vector[String] =
    list(json, path*).map(_.asString.getOrElse(fail("text")))
  private def column(json: Json, listed: (String, String)): Vector[Option[String]] =
    list(json, listed._1).map(optional(_, listed._2))
  private def refused(json: Json): (String, String, String) =
    val problem = list(json, "problems").headOption.getOrElse(fail(s"no problem: ${shown(json)}"))
    (text(problem, "group"), text(problem, "case"), text(problem, "text"))

  private def encoded(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)

  private def put(title: String, year: Int, author: String, doi: Option[String], status: String): String =
    val written = doi.fold("null")(found => s"\"$found\"")
    s"""{"title":"$title","authors":["$author"],"year":$year,"doi":$written,"status":"$status","summary":"A study: $title."}"""

  test(
    "discovery, lookups, references, follow-ups, retractions and assessments answer their outcomes over REST and MCP"
  ):
    TestDatabase.scratch("a1discoveries") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a1-discovery-routes")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        served(database) { (client, port, upstream, drain) =>
          def exchange(method: String, path: String, body: String): (Int, Json, Vector[Asked]) =
            val _ = upstream.taken()
            val answer = basicRequest
              .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
              .header("Content-Type", "application/json")
              .body(body)
              .send(client)
            val asked = upstream.taken().map(Asked.of)
            (answer.code.code, readFromString[Json](answer.body.merge), asked)
          def get(path: String): (Int, Json, Vector[Asked]) = exchange(method = "GET", path = path, body = "")
          def post(path: String, body: String): (Int, Json, Vector[Asked]) =
            exchange(method = "POST", path = path, body = body)
          def ok(answer: (Int, Json, Vector[Asked])): (Json, Vector[Asked]) =
            assertEquals(answer._1, 200, answer._2.toString)
            (answer._2, answer._3)
          def tool(name: String, arguments: String): (Option[String], Json, Vector[Asked]) =
            val _ = upstream.taken()
            val request =
              s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
            val body = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
              .header("Content-Type", "application/json")
              .body(request)
              .send(client)
              .body
              .merge
            val answer = readFromString[Json](body)
            val said = answer.asObject
              .flatMap(_("result"))
              .flatMap(_.asObject)
              .flatMap(_("content"))
              .flatMap(_.asArray)
              .flatMap(_.headOption)
              .flatMap(_.asObject)
              .flatMap(_("text"))
              .flatMap(_.asString)
            (said, answer, upstream.taken().map(Asked.of))
          def status(citekey: String): String = text(ok(get(s"/api/sources/$citekey"))._1, "source", "status")

          val written = Vector(
            "zqa_cited" -> put(
              title = "The harbour at Zqcove",
              year = 2001,
              author = "Bo Zqwriter",
              doi = Some("10.5555/zq.cited"),
              status = "current"
            ),
            "zqa_ref" -> put(
              title = "Copper of Zqisles",
              year = 1995,
              author = "Cy Zqmaker",
              doi = Some("10.5555/zq.ref1"),
              status = "unassessed"
            ),
            "zqa_retracted" -> put(
              title = "A retracted claim about Zqtell",
              year = 2012,
              author = "Ed Zqfalse",
              doi = Some("10.5555/zq.retracted"),
              status = "contested"
            ),
            "zqa_later" -> put(
              title = "A later reply on Zqtell",
              year = 2024,
              author = "Gus Zqlater",
              doi = Some("10.5555/zq.later"),
              status = "current"
            ),
            "zqa_nodoi" -> put(
              title = "Undated notes",
              year = 1990,
              author = "Jo Zqnotes",
              doi = None,
              status = "current"
            ),
            "zqa_kept" -> put(
              title = "A licensed Zq survey",
              year = 2020,
              author = "Qi Zqlicence",
              doi = Some("10.5555/zq.licensed"),
              status = "foundational"
            )
          )
          written.foreach { (citekey, body) =>
            val (answer, asked) = ok(exchange(method = "PUT", path = s"/api/sources/$citekey", body = body))
            assertEquals(text(answer, "source", "citekey"), citekey)
            assertEquals(asked, Vector.empty)
          }

          val (found, searched) = ok(get(s"/api/acquire/discover?q=${encoded("zq tin")}"))
          assertEquals(number(found, "count"), 5L)
          assertEquals(text(found, "query"), "zq tin")
          assertEquals(
            column(found, "works" -> "citekey").flatten,
            Vector("zqauthor2019_roads", "zqa_cited", "zqa_later", "zqnew2025_finds", "zqiso2025_isotopes")
          )
          assertEquals(list(found, "works").map(flag(_, "inDb")), Vector(false, true, true, false, false))
          val roads = list(found, "works").head
          assertEquals(text(roads, "doi"), "10.5555/zq.open")
          assertEquals(text(roads, "title"), "Tin roads of Zqland")
          assertEquals(texts(roads, "authors"), Vector("Ann Zqauthor", "Bo Zqwriter"))
          assertEquals(number(roads, "year"), 2019L)
          assertEquals(number(roads, "citedByCount"), 120L)
          assertEquals(text(roads, "venue"), "Journal of Zq Studies")
          assertEquals(text(roads, "abstractText"), "Zq abstract.")
          assertEquals(text(roads, "workType"), "article")
          assert(flag(roads, "isOa"))
          assertEquals((text(roads, "oaStatus"), text(roads, "oaLicence")), ("green", "cc-by"))
          assert(!flag(roads, "isRetracted"))
          assert(text(roads, "openalexId").startsWith("W"), roads)
          val search = searched match
            case Vector(one) => one
            case other       => fail(s"one search expected, asked ${other.mkString(", ")}")
          assertEquals(search.path, "/openalex/works")
          assertEquals(search.parameter("search"), Some("zq tin"))
          assertEquals(search.parameter("per-page"), Some("25"))
          assertEquals(search.parameter("sort"), Some("relevance_score:desc"))
          assertEquals(search.parameter("mailto"), Some("oracle@example.org"))
          assert(search.parameter("filter").exists(_.contains("type:article|book|book-chapter")), search)
          assert(search.parameter("filter").exists(_.startsWith("from_publication_date:")), search)
          assert(search.selects(workFields), search)

          val (narrowed, narrowedAsked) =
            ok(get(s"/api/acquire/discover?q=${encoded("zq tin")}&notInDb=true&since=2010&sort=cited&limit=2"))
          assertEquals(
            column(narrowed, "works" -> "citekey").flatten,
            Vector("zqauthor2019_roads", "zqnew2025_finds", "zqiso2025_isotopes")
          )
          assertEquals(number(narrowed, "count"), 3L)
          assert(list(narrowed, "works").forall(!flag(_, "inDb")))
          val narrowSearch = narrowedAsked.headOption.getOrElse(fail("no search"))
          assertEquals(narrowedAsked.size, 1)
          assertEquals(narrowSearch.parameter("per-page"), Some("2"))
          assertEquals(narrowSearch.parameter("sort"), Some("cited_by_count:desc"))
          assert(
            narrowSearch.parameter("filter").exists(_.startsWith("from_publication_date:2010-01-01")),
            narrowSearch
          )

          val blank = get(s"/api/acquire/discover?q=${encoded("  ")}")
          assertEquals(blank._1, 400)
          assertEquals(refused(blank._2), ("acquire", "QueryGiven", "the query is empty — give the words to find"))
          assertEquals(blank._3, Vector.empty)

          def looked(id: String): (Json, Asked) =
            val (work, asked) = ok(get(s"/api/acquire/meta?id=${encoded(id)}"))
            asked match
              case Vector(one) => (work, one)
              case other       => fail(s"$id: one lookup expected, asked ${other.mkString(", ")}")
          val (open, openAsked) = looked("10.5555/zq.open")
          assertEquals(open, roads)
          assertEquals(openAsked.path, "/openalex/works/https://doi.org/10.5555/zq.open")
          assert(openAsked.selects(workFields), openAsked)
          assertEquals(openAsked.parameter("mailto"), Some("oracle@example.org"))
          Vector("https://doi.org/10.5555/ZQ.CITED", "zqa_cited").foreach { id =>
            val (cited, citedAsked) = looked(id)
            assertEquals(text(cited, "citekey"), "zqa_cited", id)
            assert(flag(cited, "inDb"), id)
            assertEquals(number(cited, "citedByCount"), 40L, id)
            assertEquals(citedAsked.path, "/openalex/works/https://doi.org/10.5555/zq.cited", id)
          }
          val (preprint, preprintAsked) = looked("arxiv:2101.00001")
          assertEquals(text(preprint, "doi"), "10.48550/arxiv.2101.00001")
          assertEquals(text(preprint, "citekey"), "zqarx2021_preprint")
          assert(!flag(preprint, "inDb"))
          assertEquals(preprintAsked.path, "/openalex/works/https://doi.org/10.48550/arxiv.2101.00001")

          val noDoi = get("/api/acquire/meta?id=zqa_nodoi")
          assertEquals(noDoi._1, 400)
          assertEquals(
            refused(noDoi._2),
            ("acquire", "DoiRecorded", "'zqa_nodoi': no DOI recorded — nothing to look up upstream")
          )
          assertEquals(noDoi._3, Vector.empty)
          val missing = get("/api/acquire/meta?id=zqa_missing")
          assertEquals(missing._1, 404)
          assertEquals(refused(missing._2), ("source", "Missing", "no source has this citekey"))
          assertEquals(missing._3, Vector.empty)
          val unknown = get(s"/api/acquire/meta?id=${encoded("10.5555/zq.unknown")}")
          assertEquals(unknown._1, 502)
          val (unknownGroup, unknownCase, unknownText) = refused(unknown._2)
          assertEquals((unknownGroup, unknownCase), ("acquire", "Http"))
          assert(unknownText.startsWith("Crossref answered HTTP 404 at "), unknownText)
          assert(unknownText.contains("/crossref/works/10.5555/zq.unknown"), unknownText)
          assertEquals(
            unknown._3.map(_.path),
            Vector("/openalex/works/https://doi.org/10.5555/zq.unknown", "/crossref/works/10.5555/zq.unknown")
          )

          Vector(
            "https://en.wikipedia.org/wiki/Zqland" -> "Zqland",
            "https://en.wikipedia.org/" -> "https://en.wikipedia.org"
          )
            .foreach { (url, page) =>
              val (cited, asked) = ok(get(s"/api/acquire/wikirefs?url=${encoded(url)}"))
              assertEquals(text(cited, "url"), url)
              assertEquals(text(cited, "article"), "Zqland")
              assertEquals(texts(cited, "dois"), Vector("10.5555/zq.cited", "10.5555/zq.unheld"))
              assertEquals(number(cited, "doiCount"), 2L)
              assertEquals(texts(cited, "known"), Vector("10.5555/zq.cited"))
              assertEquals(texts(cited, "arxiv"), Vector("2101.00001"))
              assertEquals(asked.map(_.path), Vector("/wikipedia"))
              assertEquals(asked.head.parameter("action"), Some("parse"))
              assertEquals(asked.head.parameter("page"), Some(page))
              assertEquals(asked.head.parameter("prop"), Some("wikitext"))
            }

          val (references, referencesAsked) =
            ok(post(path = "/api/acquire/refs", body = """{"id":"10.5555/zq.open"}"""))
          assertEquals(text(references, "backend"), "crossref")
          assertEquals((number(references, "count"), number(references, "resolved")), (3L, 1L))
          assertEquals(number(references, "edgesAdded"), 0L)
          assertEquals(text(references, "target"), "10.5555/zq.open")
          assertEquals(column(references, "references" -> "citekey"), Vector(Some("zqa_ref"), None, None))
          assertEquals(column(references, "references" -> "doi"), Vector(Some("10.5555/zq.ref1"), None, None))
          assertEquals(
            column(references, "references" -> "title"),
            Vector(Some("Copper of Zqisles"), Some("The harbour at Zqcove"), None)
          )
          assertEquals(column(references, "references" -> "raw"), Vector(None, None, Some("An unknown Zq work, 1904.")))
          assertEquals(texts(list(references, "references")(1), "authors"), Vector("Zqwriter"))
          assertEquals(referencesAsked.map(_.path), Vector("/crossref/works/10.5555/zq.open"))
          assertEquals(referencesAsked.head.parameter("mailto"), Some("oracle@example.org"))
          val referencesNoDoi = post(path = "/api/acquire/refs", body = """{"id":"zqa_nodoi"}""")
          assertEquals(referencesNoDoi._1, 400)
          assertEquals(
            refused(referencesNoDoi._2),
            ("acquire", "DoiRecorded", "'zqa_nodoi': no DOI — a reference list needs one")
          )
          assertEquals(referencesNoDoi._3, Vector.empty)

          def followed(body: String, limit: String): Json =
            val (citing, asked) = ok(post(path = "/api/acquire/followups", body = body))
            assertEquals(
              asked.map(_.path),
              Vector("/openalex/works/https://doi.org/10.5555/zq.cited", "/s2/paper/DOI:10.5555/zq.cited/citations"),
              body
            )
            assertEquals(asked(1).parameter("limit"), Some(limit), body)
            assert(asked(1).parameter("fields").exists(_.contains("contexts")), body)
            assertEquals(text(citing, "backend"), "semantic-scholar", body)
            assertEquals(text(citing, "target"), "zqa_cited", body)
            assertEquals(text(citing, "doi"), "10.5555/zq.cited", body)
            citing
          val citing = followed(body = """{"id":"zqa_cited"}""", limit = "100")
          assertEquals(number(citing, "count"), 2L)
          assertEquals(number(citing, "edgesAdded"), 0L)
          assertEquals(column(citing, "followups" -> "citekey"), Vector(Some("zqa_later"), None))
          assertEquals(
            column(citing, "followups" -> "doi"),
            Vector(Some("10.5555/zq.later"), Some("10.5555/zq.elsewhere"))
          )
          assertEquals(list(citing, "followups").map(flag(_, "isInfluential")), Vector(true, false))
          assertEquals(column(citing, "followups" -> "proposedKind").flatten, Vector("cites", "cites"))
          assertEquals(
            texts(list(citing, "followups").head, "contexts"),
            Vector("Zq tin roads were wrong, as we show.")
          )
          assertEquals(texts(list(citing, "followups").head, "intents"), Vector("background"))
          assertEquals(edges(database), Vector.empty)
          val recent = followed(body = """{"id":"zqa_cited","since":2024}""", limit = "100")
          assertEquals(column(recent, "followups" -> "citekey"), Vector(Some("zqa_later")))
          assertEquals(number(recent, "edgesAdded"), 0L)
          val applied = followed(body = """{"id":"zqa_cited","since":2020,"limit":5,"apply":true}""", limit = "5")
          assertEquals(number(applied, "count"), 2L)
          assertEquals(number(applied, "edgesAdded"), 1L)
          assertEquals(edges(database), Vector(("zqa_later", "zqa_cited", "cites")))

          val source = "http://127.0.0.1:PORT/rw/retractions.csv"
          val (before, beforeAsked) = ok(get("/api/acquire/retractions"))
          assertEquals((number(before, "rows"), flag(before, "running"), text(before, "source")), (0L, false, source))
          assertEquals(beforeAsked, Vector.empty)
          val (started, _) = ok(post(path = "/api/acquire/retractions", body = ""))
          assertEquals((number(started, "rows"), flag(started, "running")), (0L, true))
          val _ = upstream.taken()
          drain()
          assertEquals(upstream.taken().map(Asked.of).map(_.path), Vector("/rw/retractions.csv"))
          val (after, _) = ok(get("/api/acquire/retractions"))
          assertEquals((number(after, "rows"), flag(after, "running")), (2L, false))
          assertEquals(optional(after, "error"), None)

          def assessed(body: String, doi: String): Json =
            val (assessment, asked) = ok(post(path = "/api/acquire/assess", body = body))
            assertEquals(
              asked.map(_.path),
              Vector(s"/crossref/works/$doi", s"/openalex/works/https://doi.org/$doi"),
              body
            )
            assertEquals(text(assessment, "doi"), doi, body)
            assessment
          val reported = assessed(body = """{"id":"zqa_ref"}""", doi = "10.5555/zq.ref1")
          assertEquals(text(reported, "verdict"), "current")
          assertEquals(optional(reported, "applied"), None)
          assertEquals(optional(reported, "citekey"), Some("zqa_ref"))
          assert(optional(reported, "checkedAt").nonEmpty, reported)
          assertEquals((number(reported, "citedByCount"), number(reported, "year")), (3L, 1995L))
          assertEquals(text(reported, "recommendation"), "KEEP — 3 citation(s), no amendment on record")
          assert(!flag(reported, "flagged") && !flag(reported, "isRetracted"), reported)
          assertEquals(status("zqa_ref"), "unassessed")
          val statusWritten = assessed(body = """{"id":"zqa_ref","apply":true}""", doi = "10.5555/zq.ref1")
          assertEquals(optional(statusWritten, "applied"), Some("current"))
          assertEquals(status("zqa_ref"), "current")
          val alike = assessed(body = """{"id":"zqa_cited","apply":true}""", doi = "10.5555/zq.cited")
          assertEquals((optional(alike, "applied"), optional(alike, "kept")), (Some("current"), None))
          val kept = assessed(body = """{"id":"zqa_kept","apply":true}""", doi = "10.5555/zq.licensed")
          assertEquals(text(kept, "verdict"), "current")
          assertEquals((optional(kept, "applied"), optional(kept, "kept")), (None, Some("foundational")))
          assertEquals(status("zqa_kept"), "foundational")
          val forced =
            assessed(body = """{"id":"zqa_kept","apply":true,"forceStatus":true}""", doi = "10.5555/zq.licensed")
          assertEquals((optional(forced, "applied"), optional(forced, "kept")), (Some("current"), None))
          assertEquals(status("zqa_kept"), "current")
          val retracted = assessed(body = """{"id":"zqa_retracted","apply":true}""", doi = "10.5555/zq.retracted")
          assertEquals(text(retracted, "verdict"), "retracted")
          assertEquals(optional(retracted, "applied"), Some("retracted"))
          assert(flag(retracted, "flagged") && flag(retracted, "isRetracted"), retracted)
          assert(text(retracted, "recommendation").startsWith("EXCLUDE"), retracted)
          assertEquals(
            list(retracted, "crossrefUpdates").map(update =>
              (text(update, "kind"), text(update, "label"), text(update, "doi"))
            ),
            Vector(("retraction", "Retraction", "10.5555/zq.retraction-notice"))
          )
          assertEquals(
            list(retracted, "retractionWatch").map(notice => (text(notice, "nature"), text(notice, "reason"))),
            Vector(("Retraction", "+Concerns/Issues About Data"))
          )
          assertEquals(status("zqa_retracted"), "retracted")
          val unheld = assessed(body = """{"id":"10.5555/zq.closed"}""", doi = "10.5555/zq.closed")
          assertEquals((optional(unheld, "citekey"), optional(unheld, "checkedAt")), (None, None))
          assertEquals((number(unheld, "citedByCount"), number(unheld, "year")), (5L, 2021L))
          val recorded = Vector(
            "zqa_cited" -> "current",
            "zqa_kept" -> "current",
            "zqa_ref" -> "current",
            "zqa_retracted" -> "retracted"
          )
          assertEquals(assessments(database), recorded)
          val assessNoDoi = post(path = "/api/acquire/assess", body = """{"id":"zqa_nodoi"}""")
          assertEquals(assessNoDoi._1, 400)
          assertEquals(
            refused(assessNoDoi._2),
            ("acquire", "DoiRecorded", "'zqa_nodoi': no DOI — an assessment needs one")
          )
          assertEquals(assessNoDoi._3, Vector.empty)
          val badId = post(path = "/api/acquire/assess", body = """{"id":"not an id!"}""")
          assertEquals(badId._1, 400)
          assertEquals(
            refused(badId._2),
            ("acquire", "IdentifierKind", "'not an id!' is neither a DOI, an arXiv id, nor a citekey")
          )
          assertEquals(badId._3, Vector.empty)
          assertEquals(assessments(database), recorded)

          val (discovered, discoveredAsked) =
            said(tool(name = "discover", arguments = """{"q":"zq tin","notInDb":"true"}"""))
          assert(discovered.startsWith("### 3 work(s) for “zq tin”"), discovered)
          Vector("zqauthor2019_roads", "zqnew2025_finds", "zqiso2025_isotopes").foreach(key =>
            assert(discovered.contains(s"| $key |"), discovered)
          )
          assert(!discovered.contains("zqa_cited"), discovered)
          assertEquals(discoveredAsked.map(_.parameter("search")), Vector(Some("zq tin")))
          val (meta, metaAsked) = said(tool(name = "work_meta", arguments = """{"id":"10.5555/zq.cited"}"""))
          assert(meta.startsWith("# The harbour at Zqcove"), meta)
          assert(meta.contains("_Already in the corpus as `zqa_cited`._"), meta)
          assertEquals(metaAsked.map(_.path), Vector("/openalex/works/https://doi.org/10.5555/zq.cited"))
          val (wiki, wikiAsked) =
            said(tool(name = "wikirefs", arguments = """{"url":"https://en.wikipedia.org/wiki/Zqland"}"""))
          assert(wiki.startsWith("### Zqland — 2 DOI(s), 1 arXiv id(s)"), wiki)
          assert(wiki.contains("| [10.5555/zq.cited](https://doi.org/10.5555/zq.cited) | in db |"), wiki)
          assertEquals(wikiAsked.map(_.parameter("page")), Vector(Some("Zqland")))
          val (deposited, depositedAsked) = said(tool(name = "refs", arguments = """{"body":{"id":"zqa_cited"}}"""))
          assertEquals(deposited, "_No reference list deposited for **zqa_cited** (backend: openalex)._")
          assertEquals(
            depositedAsked.map(_.path),
            Vector("/crossref/works/10.5555/zq.cited", "/openalex/works/https://doi.org/10.5555/zq.cited")
          )
          assertEquals(depositedAsked(1).parameter("select"), Some("referenced_works"))
          val (assessment, assessmentAsked) = said(tool(name = "assess", arguments = """{"body":{"id":"zqa_later"}}"""))
          assert(assessment.startsWith("### ✓ CURRENT — zqa_later"), assessment)
          assert(assessment.contains("Re-run with `--apply`"), assessment)
          assertEquals(assessmentAsked.size, 2)
          assertEquals(status("zqa_later"), "current")
          val (mirror, mirrorAsked) = said(tool(name = "retractions", arguments = "{}"))
          assertEquals(mirror, s"Retraction Watch mirror: **2** row(s) from $source.")
          assertEquals(mirrorAsked, Vector.empty)
          val (followups, followupsAsked) =
            said(tool(name = "followups", arguments = """{"body":{"id":"zqa_cited"}}"""))
          assert(followups.startsWith("### 2 paper(s) citing zqa_cited · via semantic-scholar"), followups)
          assert(followups.contains("| `zqa_later` |"), followups)
          assertEquals(followupsAsked.flatMap(_.parameter("limit")), Vector("100"))
          Vector("discover", "assess").foreach { name =>
            val (_, answer, asked) = tool(name = name, arguments = "{}")
            assert(
              answer.asObject.flatMap(_("error")).nonEmpty || isError(answer),
              s"$name {} answered ${shown(answer)}"
            )
            assertEquals(asked, Vector.empty)
          }
          assertEquals(assessments(database), (recorded :+ ("zqa_later" -> "current")).sortBy(_._1))

          val opened = put(
            title = "Tin roads of Zqland",
            year = 2019,
            author = "Ann Zqauthor",
            doi = Some("10.5555/zq.open"),
            status = "current"
          )
          val _ = ok(exchange(method = "PUT", path = "/api/sources/zqa_open", body = opened))
          val (listed, _) = ok(post(path = "/api/acquire/refs", body = """{"id":"zqa_open"}"""))
          assertEquals((text(listed, "target"), number(listed, "edgesAdded")), ("zqa_open", 0L))
          val (linked, _) = ok(post(path = "/api/acquire/refs", body = """{"id":"zqa_open","apply":true}"""))
          assertEquals(column(linked, "references" -> "citekey"), Vector(Some("zqa_ref"), None, None))
          assertEquals(number(linked, "edgesAdded"), 1L)
          assertEquals(
            edges(database),
            Vector(("zqa_later", "zqa_cited", "cites"), ("zqa_open", "zqa_ref", "references"))
          )
        }
      }
    }

  private def said(answer: (Option[String], Json, Vector[Asked])): (String, Vector[Asked]) =
    answer match
      case (Some(text), _, asked) => (text, asked)
      case (None, json, _)        => fail(s"no text in ${shown(json)}")

  private def isError(answer: Json): Boolean =
    answer.asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("isError"))
      .flatMap(_.asBoolean)
      .contains(true)

  private def edges(database: Database): Vector[(String, String, String)] =
    database.transactor
      .read(sql"SELECT src, dst, kind FROM edges ORDER BY src, dst, kind".query[(String, String, String)].rows)
      .fold(problems => fail(problems.toString), identity)

  private def assessments(database: Database): Vector[(String, String)] =
    database.transactor
      .read(sql"SELECT citekey, verdict FROM assessments ORDER BY citekey".query[(String, String)].rows)
      .fold(problems => fail(problems.toString), identity)

  private def served[A](database: Database)(
      use: (SyncBackend, Int, DiscoveryUpstream, () => Unit) -> A
  ): A =
    val library = LibraryStores.settings
    val sources = LibraryStores.stored(database)
    val upstream = DiscoveryUpstream()
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestLibraryComposition
      .Boot(
        TestLibraryDefaults.bundled + DiscoveryUpstream.overrides,
        Vector(loopback),
        TestLibraryDefaults.owner,
        upstreams = upstream.http,
        assessments =
          Some(AssessmentService(database.transactor, PostgresAssessmentRepository(), TestLibraryDefaults.clock))
      )
      .serving(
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

object DiscoveryRoutesSuite:
  def workFields: Set[String] = Set(
    "id",
    "doi",
    "display_name",
    "publication_year",
    "authorships",
    "open_access",
    "primary_location",
    "best_oa_location",
    "cited_by_count",
    "is_retracted",
    "type",
    "abstract_inverted_index",
    "referenced_works"
  )

  final case class Asked(path: String, parameters: Vector[(String, String)]):
    def parameter(name: String): Option[String] = parameters.collectFirst { case (`name`, value) => value }
    def selects(fields: Set[String]): Boolean =
      parameter("select").exists(listed => fields.subsetOf(listed.split(',').toSet))

  object Asked:
    def of(line: String): Asked =
      val whole = line.stripPrefix("GET ")
      val (path, query) = whole.span(_ != '?')
      Asked(
        path,
        query
          .drop(1)
          .split('&')
          .toVector
          .filter(_.nonEmpty)
          .map(pair =>
            val (name, value) = pair.span(_ != '=')
            (URLDecoder.decode(name, StandardCharsets.UTF_8), URLDecoder.decode(value.drop(1), StandardCharsets.UTF_8))
          )
      )
