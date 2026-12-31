package com.histmersion
package server

import domain.library.acquisition.Scholarly
import kernel.boundary.text.Show.shown
import util.http.{Http, Response, Status}
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

final class DiscoveryUpstream:
  private val asked: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)

  def taken(): Vector[String] = asked.getAndSet(Vector.empty)

  def http: Http = Http.scripted { request =>
    val whole = Scholarly.Address.lift.carried(request.url).shown.stripPrefix(DiscoveryUpstream.base)
    val _ = asked.updateAndGet(_ :+ s"GET $whole")
    val (path, query) = whole.span(_ != '?')
    val (status, _, body) = DiscoveryUpstream.answer(path = path, query = query.drop(1))
    Right(Response(if status == 200 then Status(200) else Status(404), Vector.empty, Content.utf8(body)))
  }

object DiscoveryUpstream:
  val base: String = "http://127.0.0.1:PORT"

  def overrides: String =
    s"""
       |histmersion.acquire {
       |  contact-email = "oracle@example.org"
       |  openalex.url = "$base/openalex"
       |  crossref.url = "$base/crossref"
       |  unpaywall.url = "$base/unpaywall"
       |  semantic-scholar.url = "$base/s2"
       |  wikipedia.url = "$base/wikipedia"
       |  retraction-watch.csv-url = "$base/rw/retractions.csv"
       |}
       |""".stripMargin

  private def js(text: String): (Int, String, String) = (200, "application/json", text)
  private def missing: (Int, String, String) = (404, "text/plain", "not found")
  private def str(text: String): Json = Json.fromString(text)
  private def text(json: Json): String = writeToString(json)

  private def work(
      doi: String,
      title: String,
      year: Int,
      authors: List[String],
      cited: Int,
      open: Option[(String, String)] = None
  ): Json =
    Json.obj(
      "id" -> str(s"https://openalex.org/W${doi.hashCode.abs.toString}"),
      "doi" -> str(s"https://doi.org/$doi"),
      "display_name" -> str(title),
      "publication_year" -> Json.fromInt(year),
      "authorships" -> Json.fromValues(authors.map(a => Json.obj("author" -> Json.obj("display_name" -> str(a))))),
      "open_access" -> Json.obj(
        "is_oa" -> Json.fromBoolean(open.isDefined),
        "oa_status" -> str(open.fold("closed")(_._1)),
        "oa_url" -> Json.Null
      ),
      "primary_location" -> Json.obj(
        "source" -> Json.obj("display_name" -> str("Journal of Zq Studies")),
        "landing_page_url" -> str(s"https://doi.org/$doi")
      ),
      "best_oa_location" -> open.fold(Json.Null)((_, licence) =>
        Json.obj("license" -> str(licence), "landing_page_url" -> Json.Null)
      ),
      "cited_by_count" -> Json.fromInt(cited),
      "is_retracted" -> Json.fromBoolean(doi == "10.5555/zq.retracted"),
      "type" -> str("article"),
      "abstract_inverted_index" -> Json.obj(
        "Zq" -> Json.fromValues(List(Json.fromInt(0))),
        "abstract." -> Json.fromValues(List(Json.fromInt(1)))
      ),
      "referenced_works" -> Json.fromValues(Nil)
    )

  private def works: Map[String, Json] = Map(
    "10.5555/zq.open" -> work(
      doi = "10.5555/zq.open",
      title = "Tin roads of Zqland",
      year = 2019,
      authors = List("Ann Zqauthor", "Bo Zqwriter"),
      cited = 120,
      open = Some(("green", "cc-by"))
    ),
    "10.5555/zq.cited" -> work(
      doi = "10.5555/zq.cited",
      title = "The harbour at Zqcove",
      year = 2001,
      authors = List("Bo Zqwriter"),
      cited = 40
    ),
    "10.5555/zq.ref1" -> work(
      doi = "10.5555/zq.ref1",
      title = "Copper of Zqisles",
      year = 1995,
      authors = List("Cy Zqmaker"),
      cited = 3
    ),
    "10.5555/zq.closed" -> work(
      doi = "10.5555/zq.closed",
      title = "A closed study of Zqtell",
      year = 2021,
      authors = List("Di Zqreader"),
      cited = 5
    ),
    "10.5555/zq.licensed" -> work(
      doi = "10.5555/zq.licensed",
      title = "A licensed Zq survey",
      year = 2020,
      authors = List("Qi Zqlicence"),
      cited = 7
    ),
    "10.5555/zq.gold" -> work(
      doi = "10.5555/zq.gold",
      title = "Gold open access on a refusing host",
      year = 2022,
      authors = List("Fay Zqgold"),
      cited = 9,
      open = Some(("gold", "cc-by-4.0"))
    ),
    "10.5555/zq.retracted" -> work(
      doi = "10.5555/zq.retracted",
      title = "A retracted claim about Zqtell",
      year = 2012,
      authors = List("Ed Zqfalse"),
      cited = 80
    ),
    "10.5555/zq.later" -> work(
      doi = "10.5555/zq.later",
      title = "A later reply on Zqtell",
      year = 2024,
      authors = List("Gus Zqlater"),
      cited = 1
    ),
    "10.5555/zq.fresh1" -> work(
      doi = "10.5555/zq.fresh1",
      title = "New finds at Zqtell",
      year = 2025,
      authors = List("Mo Zqnew", "Ni Zqnew"),
      cited = 0
    ),
    "10.5555/zq.fresh2" -> work(
      doi = "10.5555/zq.fresh2",
      title = "Tin isotopes of Zqland",
      year = 2025,
      authors = List("Ox Zqiso"),
      cited = 2
    ),
    "10.48550/arxiv.2101.00001" -> work(
      doi = "10.48550/arxiv.2101.00001",
      title = "A preprint on Zq metallurgy",
      year = 2021,
      authors = List("Hal Zqarx"),
      cited = 2
    )
  )

  private def openalex(path: String, query: Option[String]): (Int, String, String) =
    val prefix = "/openalex/works/https://doi.org/"
    if path.startsWith(prefix) then
      works.get(path.stripPrefix(prefix).toLowerCase(Locale.ROOT)).fold(missing)(w => js(text(w)))
    else if query.exists(_.contains("search=")) then
      js(
        text(
          Json.obj(
            "results" -> Json.fromValues(
              List("zq.open", "zq.cited", "zq.later", "zq.fresh1", "zq.fresh2").flatMap(d => works.get(s"10.5555/$d"))
            )
          )
        )
      )
    else js("""{"results":[]}""")

  private def crossref(path: String): (Int, String, String) =
    path.stripPrefix("/crossref/works/").toLowerCase(Locale.ROOT) match
      case "10.5555/zq.open" =>
        js(
          """{"message":{"DOI":"10.5555/zq.open","title":["Tin roads of Zqland"],"reference":[
            |{"DOI":"10.5555/zq.ref1","article-title":"Copper of Zqisles","year":"1995"},
            |{"article-title":"The harbour at Zqcove","author":"Zqwriter","year":"2001"},
            |{"unstructured":"An unknown Zq work, 1904."}]}}""".stripMargin
        )
      case "10.5555/zq.retracted" =>
        js(
          """{"message":{"DOI":"10.5555/zq.retracted","title":["A retracted claim about Zqtell"],
            |"update-to":[{"type":"retraction","label":"Retraction","DOI":"10.5555/zq.retraction-notice"}]}}""".stripMargin
        )
      case doi if works.contains(doi) => js(s"""{"message":{"DOI":"$doi","title":["$doi"]}}""")
      case _                          => missing

  private def s2: String =
    """{"offset":0,"data":[
      |{"intents":["background"],"contexts":["Zq tin roads were wrong, as we show."],"isInfluential":true,
      | "citingPaper":{"title":"A later reply on Zqtell","year":2024,"externalIds":{"DOI":"10.5555/zq.later"},"citationCount":1}},
      |{"intents":[],"contexts":[],"isInfluential":false,
      | "citingPaper":{"title":"A study not held","year":2023,"externalIds":{"DOI":"10.5555/zq.elsewhere"},"citationCount":0}}
      |]}""".stripMargin

  private def wiki: String =
    """{"parse":{"title":"Zqland","wikitext":{"*":"Zqland {{cite journal |doi=10.5555/zq.cited}} and {{cite journal |doi=10.5555/zq.unheld}} arXiv:2101.00001"}}}"""

  private def retractions: String =
    """Record ID,Title,RetractionDate,OriginalPaperDOI,RetractionNature,Reason
      |1,"A retracted claim about Zqtell",3/4/2020 0:00,10.5555/zq.retracted,Retraction,"+Concerns/Issues About Data"
      |2,"Another",1/2/2019 0:00,10.5555/zq.other,Correction,"+Error in Text"
      |""".stripMargin

  def answer(path: String, query: String): (Int, String, String) = answer(path = path, query = Option(query))

  def answer(path: String, query: Option[String]): (Int, String, String) = path match
    case p if p.startsWith("/openalex/") => openalex(path = p, query = query)
    case p if p.startsWith("/crossref/") => crossref(p)
    case p if p.startsWith("/s2/")       => js(s2)
    case p if p.startsWith("/wikipedia") => js(wiki)
    case "/rw/retractions.csv"           => (200, "text/csv", retractions)
    case _                               => missing
