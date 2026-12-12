package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.util.http.{Http, Request, Response, Status}
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class HttpScholarlySuite extends FunSuite:
  private def settings: Scholarly.Settings = Scholarly.Settings(
    openalex = Scholarly.Address("http://zq.test/openalex"),
    crossref = Scholarly.Address("http://zq.test/crossref"),
    unpaywall = Scholarly.Address("http://zq.test/unpaywall"),
    semantic = Scholarly.Address("http://zq.test/s2"),
    wikipedia = Scholarly.Address("http://zq.test/wikipedia"),
    retractions = Scholarly.Address("http://zq.test/rw/retractions.csv"),
    contact = Some(Scholarly.Contact("oracle@example.org"))
  )

  private def work(doi: String, title: String): String =
    s"""{"id":"https://openalex.org/W1","doi":"https://doi.org/$doi","display_name":"$title","publication_year":2019,
       |"authorships":[{"author":{"display_name":"Ann Zqauthor"}}],
       |"open_access":{"is_oa":true,"oa_status":"green","oa_url":null},
       |"primary_location":{"source":{"display_name":"Journal of Zq Studies"}},
       |"best_oa_location":{"license":"cc-by","landing_page_url":null},"cited_by_count":120,"is_retracted":false,
       |"type":"article","abstract_inverted_index":{"Zq":[0],"abstract.":[1]},"referenced_works":[]}""".stripMargin

  private def answered(asked: AtomicReference[Vector[Scholarly.Address]])(text: Request -> String): Http =
    Http.scripted(request =>
      val address = Scholarly.Address.lift.carried(request.url)
      val _ = asked.updateAndGet(_ :+ address)
      val body = text(request)
      Right(Response(if body.isEmpty then Status(404) else Status(200), Vector.empty, Content.utf8(body)))
    )

  test("a search asks OpenAlex as master asked it, and reads its works"):
    val asked = AtomicReference(Vector.empty[Scholarly.Address])
    val scholarly = HttpScholarly(
      answered(asked)(_ => s"""{"results":[${work("10.5555/zq.open", "Tin roads of Zqland")}]}"""),
      settings
    )
    val found = scholarly.search(
      Scholarly.Search(Scholarly.Query("zq tin"), Year(1900L), Scholarly.Sort.Relevance, Scholarly.Limit(25))
    )
    assertEquals(
      asked.get(),
      Vector(
        Scholarly.Address(
          "http://zq.test/openalex/works?search=zq+tin&per-page=25&sort=relevance_score:desc" +
            "&filter=from_publication_date:1900-01-01,type:article%7Cbook%7Cbook-chapter" +
            "&select=id,doi,display_name,publication_year,authorships,open_access,primary_location,best_oa_location," +
            "locations,cited_by_count,is_retracted,type,abstract_inverted_index,referenced_works" +
            "&mailto=oracle@example.org"
        )
      )
    )
    val read: Vector[Work] = found match
      case Right(works)   => works
      case Left(problems) => fail(problems.toString)
    assertEquals(read.map(_.doi), Vector(Some(Work.Doi("10.5555/zq.open"))))
    assertEquals(read.map(_.title), Vector(Some(Work.Title("Tin roads of Zqland"))))
    assertEquals(read.map(_.summary), Vector(Some(Work.Abstract("Zq abstract."))))
    assertEquals(read.map(_.access), Vector(Work.Access.Open))
    assertEquals(read.map(_.licence), Vector(Some(Work.Licence("cc-by"))))
    assertEquals(read.flatMap(_.proposed), Vector(Citekey("zqauthor2019_roads")))

  test("a DOI OpenAlex does not know falls back to Crossref, and a DOI neither knows is Crossref's 404"):
    val asked = AtomicReference(Vector.empty[Scholarly.Address])
    val scholarly = HttpScholarly(answered(asked)(_ => ""), settings)
    val missing = scholarly.work(Work.Doi("10.5555/zq.unknown"))
    assertEquals(asked.get().size, 2)
    missing.left.map(_.toVector) match
      case Left(Vector(Scholarly.Problem.Answered(Scholarly.Upstream.Crossref, address, status, _))) =>
        assertEquals(status, Scholarly.Status(404))
        assertEquals(
          address,
          Scholarly.Address("http://zq.test/crossref/works/10.5555/zq.unknown?mailto=oracle@example.org")
        )
      case other => fail(other.toString)

  test("references, updates, citations, an article and the mirror are read from their upstreams"):
    val asked = AtomicReference(Vector.empty[Scholarly.Address])
    val scholarly = HttpScholarly(
      answered(asked)(request =>
        Scholarly.Address.lift.carried(request.url) match
          case address
              if address == Scholarly
                .Address("http://zq.test/crossref/works/10.5555/zq.open?mailto=oracle@example.org") =>
            """{"message":{"reference":[{"DOI":"10.5555/zq.ref1","article-title":"Copper of Zqisles","year":"1995"},
              |{"unstructured":"An unknown Zq work, 1904."}],
              |"update-to":[{"type":"retraction","label":"Retraction","DOI":"10.5555/zq.notice"}]}}""".stripMargin
          case address
              if address == Scholarly
                .Address("http://zq.test/wikipedia?action=parse&page=Zqland&prop=wikitext&format=json&redirects=1") =>
            """{"parse":{"title":"Zqland","wikitext":{"*":"{{cite |doi=10.5555/zq.cited}} arXiv:2101.00001"}}}"""
          case address if address == Scholarly.Address("http://zq.test/rw/retractions.csv") =>
            "OriginalPaperDOI,RetractionNature\n10.5555/zq.open,Retraction\n"
          case _ =>
            """{"data":[{"intents":["background"],"contexts":["Zq tin roads were wrong."],"isInfluential":true,
              |"citingPaper":{"title":"A later reply","year":2024,"externalIds":{"DOI":"10.5555/zq.later"},"citationCount":1}}]}""".stripMargin
      ),
      settings
    )
    val doi = Work.Doi("10.5555/zq.open")
    assertEquals(
      scholarly.references(doi).map(listed => (listed.backend, listed.references.map(_.doi))),
      Right((Reference.Backend.Crossref, Vector(Some(Work.Doi("10.5555/zq.ref1")), None)))
    )
    assertEquals(
      scholarly.updates(doi).map(_.map(_.kind)),
      Right(Vector(Some(Assessment.Update.Kind("retraction"))))
    )
    val listed = scholarly.citing(Work.empty(doi), None, Scholarly.Limit(100)).getOrElse(fail("citing"))
    assertEquals(listed.backend, Followup.Backend.SemanticScholar)
    assertEquals(listed.followups.map(_.influence), Vector(Followup.Influence.Influential))
    assertEquals(
      asked.get().last,
      Scholarly.Address(
        "http://zq.test/s2/paper/DOI:10.5555/zq.open/citations?fields=intents,isInfluential,contexts," +
          "citingPaper.title,citingPaper.year,citingPaper.externalIds,citingPaper.citationCount&limit=100&offset=0"
      )
    )
    val article = scholarly.article(Wikirefs.Page("Zqland")).getOrElse(fail("article"))
    assertEquals(article.title, Some(Wikirefs.Page("Zqland")))
    assertEquals(
      scholarly.retractions().map(csv => Retraction.parsed(csv).map(_.doi)),
      Right(Vector(doi))
    )

  test("an answer that is no JSON is unreadable, never a guess"):
    val scholarly = HttpScholarly(
      Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("<html>")))),
      settings
    )
    assertEquals(
      scholarly.updates(Work.Doi("10.5555/zq.x")).left.map(_.toVector.map(problem => problem: Problem)),
      Left(
        Vector[Problem](
          Scholarly.Problem.Unreadable(
            Scholarly.Upstream.Crossref,
            Scholarly.Address("http://zq.test/crossref/works/10.5555/zq.x?mailto=oracle@example.org")
          )
        )
      )
    )
