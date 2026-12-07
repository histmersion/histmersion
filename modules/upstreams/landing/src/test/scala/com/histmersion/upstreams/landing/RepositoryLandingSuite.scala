package com.histmersion.upstreams.landing

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import munit.FunSuite
import scala.io.Source

final class RepositoryLandingSuite extends FunSuite:
  import RepositoryLanding.*

  private val rules = Rules(
    allowHosts = Vector(Host("allowed.example.org")),
    denyHosts = Vector(Host("denied.example.org")),
    academicWords = Vector(Word("repository"), Word("pure"), Word("uni-")),
    generators = Vector(Word("dspace"), Word("eprints")),
    denyGenerators = Vector(Word("open journal systems")),
    denyWords = Vector(Word("press"), Word("journals")),
    publisherHosts = Vector(Host("publisher.example.org"))
  )
  private val landing = RepositoryLanding(rules, Limit(400000))
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))
  private def fixture(name: String): Http.Answer.Body =
    val source = Source.fromResource(s"landing/$name")
    try body(source.mkString)
    finally source.close()
  private def candidate(url: String, kind: Kind = Kind.Unknown, open: Openness = Openness.Unknown): Candidate =
    Candidate(Http.Url.of(url), kind, open)

  test("repository HTML yields only citation links, resolves relative URLs and decodes entities"):
    val found = landing.pdfs(candidate("https://repository.example.org/item/1"), fixture("repository.html"))
    assertEquals(
      found.map(_.url),
      Vector(
        SourceFetcher.File.Url("https://repository.example.org/bitstream/paper.pdf?sequence=1&download=1"),
        SourceFetcher.File.Url("https://files.repository.example.org/second.pdf")
      )
    )
    assert(found.forall(_.source == SourceFetcher.File.Source("repository")))

  test("explicit host denies and journal generators win over index and academic signals"):
    assert(!landing.admitted(candidate("https://denied.example.org/item/1", Kind.Repository)))
    assertEquals(
      landing.pdfs(candidate("https://repository.example.edu/item/1", Kind.Repository), fixture("journal.html")),
      Vector.empty
    )
    assert(!rules.academic(Host("purepharma.example.org")))
    assert(rules.academic(Host("pure4.example.org")))
    assert(rules.academic(Host("item.uni-example.org")))
    assert(rules.denied(Host("press.example.edu")))
    assert(!rules.denied(Host("pressreader.example.org")))

  test("a user allow-host admits the host and subdomains without overriding explicit denies"):
    val page = body("<meta name=citation_pdf_url content='/paper.pdf'>")
    assertEquals(landing.pdfs(candidate("https://child.allowed.example.org/item"), page).size, 1)
    assertEquals(landing.pdfs(candidate("https://allowed.example.org.evil.example/item"), page), Vector.empty)
    val denied = rules.denyHosts :+ Host("allowed.example.org")
    val restricted = RepositoryLanding(
      Rules(
        allowHosts = rules.allowHosts,
        denyHosts = denied,
        academicWords = rules.academicWords,
        generators = rules.generators,
        denyGenerators = rules.denyGenerators,
        denyWords = rules.denyWords,
        publisherHosts = rules.publisherHosts
      ),
      Limit(400000)
    )
    assertEquals(restricted.pdfs(candidate("https://allowed.example.org/item", Kind.Repository), page), Vector.empty)

  test("publisher HTML requires an open index location and yields only its own or approved publisher hosts"):
    val open = candidate("https://publisher.example.org/article/12", Kind.Publisher, Openness.Open)
    assertEquals(
      landing.pdfs(open, fixture("publisher.html")).map(_.url),
      Vector(
        SourceFetcher.File.Url("https://publisher.example.org/journal/article/download/12/34"),
        SourceFetcher.File.Url("https://publisher.example.org/article/download/22/44"),
        SourceFetcher.File.Url("https://publisher.example.org/article/download/55/66")
      )
    )
    assert(!landing.admitted(candidate("https://publisher.example.org/article/12", Kind.Publisher)))
    assertEquals(
      landing.pdfs(candidate("https://repository.example.org/item/1"), fixture("challenge.html")),
      Vector.empty
    )

  test("OpenAlex candidates merge signals, retain order, and omit direct PDFs and images"):
    assertEquals(
      openAlex(fixture("openalex.json")),
      Right(
        Vector(
          candidate("https://repository.example.org/item/1", Kind.Repository, Openness.Open),
          candidate("https://publisher.example.org/article/1", Kind.Publisher, Openness.Open)
        )
      )
    )

  test("Unpaywall locations are open, distinct and classified by host type"):
    assertEquals(
      unpaywall(fixture("unpaywall.json")),
      Right(
        Vector(
          candidate("https://repository.example.org/item/1", Kind.Repository, Openness.Open),
          candidate("https://publisher.example.org/article/1", Kind.Publisher, Openness.Open)
        )
      )
    )
    assertEquals(openAlex(body("[]")), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))

  test("DataCite and DOI handle responses name only valid web URLs"):
    assertEquals(
      datacite(body("""{"data":{"attributes":{"url":"https://repository.example.org/item/1"}}}""")),
      Some(Http.Url("https://repository.example.org/item/1"))
    )
    assertEquals(
      handle(body("""{"values":[{"type":"URL","data":{"value":"https://publisher.example.org/article/1"}}]}""")),
      Some(Http.Url("https://publisher.example.org/article/1"))
    )
    assertEquals(datacite(body("""{"data":{"attributes":{"url":"javascript:bad"}}}""")), None)
    assertEquals(host(Http.Url("https://user@repository.example.org/item")), None)

  test("Zenodo recognizes bounded record IDs and only open PDF files, with the advertised checksum"):
    assertEquals(zenodoId(Locator("10.5281/zenodo.123")), Some(RecordId("123")))
    assertEquals(zenodoId(Locator("https://zenodo.org/records/123evil")), None)
    assertEquals(
      zenodoFiles(fixture("zenodo.json")).map(_.map(_.md5)),
      Right(Vector(Some(SourceFetcher.Copy.Md5("d41d8cd98f00b204e9800998ecf8427e"))))
    )
    assertEquals(
      zenodoFiles(
        body(
          """{"metadata":{"access_right":"restricted"},"files":[{"key":"paper.pdf","links":{"self":"https://files.example.org/paper.pdf"}}]}"""
        )
      ),
      Right(Vector.empty)
    )

  test("Invenio lists enabled completed PDFs only"):
    val listed = body(
      """{"enabled":true,"entries":[{"key":"paper.pdf","status":"completed","links":{"content":"https://repo.example.org/api/records/aa-bb/files/paper.pdf/content"}},{"key":"bad.pdf","status":"pending","links":{"content":"https://repo.example.org/bad.pdf"}}]}"""
    )
    assertEquals(invenioFiles(listed).map(_.size), Right(1))
    assertEquals(invenioFiles(body("""{"enabled":false,"entries":[]}""")), Right(Vector.empty))

  test("configured Invenio DOI prefixes require a complete record id"):
    val configured = Word("invenio.example.org=10.7777")
    assertEquals(
      InvenioRecord.of(Locator("10.7777/aa-bb"), configured).map(_.files),
      Some(Http.Url("https://invenio.example.org/api/records/aa-bb/files"))
    )
    assertEquals(InvenioRecord.of(Locator("10.7777/aa-bb/other"), configured), None)
    assertEquals(InvenioRecord.of(Locator("https://invenio.example.org.evil/records/aa-bb"), configured), None)

  test("the configured head limit bounds the markup parsed"):
    val bounded = RepositoryLanding(rules, Limit(10))
    assertEquals(
      bounded.pdfs(candidate("https://repository.example.org/item/1"), fixture("repository.html")),
      Vector.empty
    )
