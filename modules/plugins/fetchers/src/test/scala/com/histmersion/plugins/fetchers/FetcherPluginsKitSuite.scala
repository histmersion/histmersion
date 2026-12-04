package com.histmersion
package plugins.fetchers

import com.histmersion.util.problem.Text.{sentence, sentences}
import com.histmersion.plugin.{Doi, Plugin, Secret, WorkKey}
import com.histmersion.plugin.testkit.{FetchOutcome, HttpMode, PluginHarness, StubAnswer}
import com.histmersion.pluginhost.{HttpAnswer, HttpTransport}
import com.histmersion.testsupport.ComparedByValue.given

import java.nio.charset.StandardCharsets.UTF_8
import com.histmersion.domain.CoreQuota
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
@tolerated(LintRule.SilentInterp, "pending G35 (a vocabulary renders through its wire string)")
class FetcherPluginsKitSuite extends munit.FunSuite:

  private val Pdf: Array[Byte] = ("%PDF-1.5\n" + ("x" * 4096)).getBytes("ISO-8859-1")

  private def load(
      id: Plugin.Info.Id,
      stubs: Map[HttpTransport.Url, StubAnswer] = Map.empty,
      config: String = "",
      secrets: Map[Secret.Ref.ParseText, Secret.Resolved] = Map.empty
  ) =
    PluginHarness
      .load(id, config, http = HttpMode.Stub(stubs), secrets = secrets, env = Map.empty)
      .fold(e => fail(e.sentences.mkString("; ")), identity)

  private def json(s: HttpAnswer.Text) = StubAnswer.text(s, CoreQuota.HeaderValue("application/json"))

  test("each plugin loads from the class path with its defaults and the host's settings, and registers its steps"):
    val steps = Map(
      Plugin.Info.Id("archive-org") -> List("archive-org"),
      Plugin.Info.Id("oa-unpaywall") -> List("unpaywall"),
      Plugin.Info.Id("oa-core") -> List("core"),
      Plugin.Info.Id("oa-openalex") -> List("openalex"),
      Plugin.Info.Id("oa-landing") -> List("landing"),
      Plugin.Info.Id("pmc") -> List("pmc", "pmc-text"),
      Plugin.Info.Id("arxiv") -> List("arxiv")
    )
    steps.foreach { (id, fetchers) =>
      val h = load(id)
      assertEquals(h.contributions.sourceFetchers, fetchers, id)
      assertEquals(h.plugin.info.version, "0.1.0", id)
      assertEquals(h.requests, Nil, s"$id asked an upstream while registering")
    }

  test("a fetcher plugin has no setting the host owns: an endpoint in its block is refused"):
    val refused = PluginHarness.load(
      Plugin.Info.Id("arxiv"),
      "url = \"https://elsewhere.example\"",
      http = HttpMode.Offline,
      env = Map.empty
    )
    assert(refused.left.exists(_.sentences.mkString("; ").contains("is no setting of the plugin")), refused.toString)

  private val metadata = HttpTransport.Url("https://archive.org/metadata/zqbook")
  private val item =
    """{"metadata":{"identifier":"zqbook","title":"A Book"},
      |"files":[{"name":"zqbook.pdf","format":"Text PDF","size":"40000"},{"name":"zqbook.epub","format":"EPUB","size":"30000"}]}""".stripMargin
  private val book = ("PK " + "e" * 20480).getBytes(UTF_8)

  test("archive-org: no identifier is a miss, and nothing is asked"):
    val h = load(Plugin.Info.Id("archive-org"))
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/x"))))
    assert(r.outcome.isInstanceOf[FetchOutcome.Miss], r.toString)
    assertEquals(r.requests, Nil)

  test("archive-org: the preferred format, else an EPUB first"):
    val h = load(
      Plugin.Info.Id("archive-org"),
      Map(
        metadata -> json(HttpAnswer.Text(item)),
        HttpTransport.Url("https://archive.org/download/zqbook/zqbook.epub") -> StubAnswer
          .ok(HttpAnswer.Body(book), CoreQuota.HeaderValue("application/epub+zip")),
        HttpTransport.Url("https://archive.org/download/zqbook/zqbook.pdf") -> StubAnswer.ok(
          HttpAnswer.Body(Pdf ++ book),
          CoreQuota.HeaderValue("application/pdf")
        )
      )
    )
    assertEquals(h.fetch(WorkKey(archive = Some(WorkKey.Archive("zqbook")))).file.map(_.extension), Some("epub"))
    assertEquals(
      h.fetch(WorkKey(archive = Some(WorkKey.Archive("zqbook")), format = Some(WorkKey.Format("pdf"))))
        .file
        .map(_.extension),
      Some("pdf")
    )

  test("archive-org: a lending-only item is REFUSED and never downloaded"):
    val lent =
      """{"metadata":{"identifier":"zqlent","access-restricted-item":"true"},"files":[{"name":"zqlent.pdf"}]}"""
    val h = load(
      Plugin.Info.Id("archive-org"),
      Map(HttpTransport.Url("https://archive.org/metadata/zqlent") -> json(HttpAnswer.Text(lent)))
    )
    val r = h.fetch(WorkKey(archive = Some(WorkKey.Archive("zqlent"))))
    r.outcome match
      case FetchOutcome.Refused(why) => assert(why.sentences.mkString("; ").contains("lending-only"), why)
      case other                     => fail(s"not refused: $other")
    assertEquals(r.requests, List("GET https://archive.org/metadata/zqlent"))

  test("archive-org: an item with no epub/pdf file is a miss"):
    val h = load(
      Plugin.Info.Id("archive-org"),
      Map(metadata -> json(HttpAnswer.Text("""{"metadata":{},"files":[{"name":"zqbook.djvu"}]}""")))
    )
    assert(
      h.fetch(WorkKey(archive = Some(WorkKey.Archive("zqbook"))))
        .answers
        .exists(_.why.sentence.contains("no copy 'zqbook'"))
    )

  test("oa-unpaywall asks with its own contact-email, as its `email` parameter only"):
    val h = load(
      Plugin.Info.Id("oa-unpaywall"),
      Map(
        HttpTransport.Url("https://api.unpaywall.org/v2/10.1/up?email=plugin@example.org") ->
          json(HttpAnswer.Text("""{"best_oa_location":{"url_for_pdf":"https://repo.example.org/up.pdf"}}""")),
        HttpTransport.Url("https://repo.example.org/up.pdf") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      ),
      "contact-email = \"plugin@example.org\""
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/up"))))
    assertEquals(r.file.map(_.source), Some("unpaywall"), r.toString)

  test("oa-unpaywall without any contact does not ask Unpaywall (it answers 422)"):
    val h = load(Plugin.Info.Id("oa-unpaywall"))
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/up"))))
    assertEquals(r.requests, Nil)

  test("oa-core's api-key is a secret reference: CORE gets the value, a recording only the placeholder"):
    val h = load(
      Plugin.Info.Id("oa-core"),
      Map(
        HttpTransport.Url("https://api.core.ac.uk/v3/search/works/?q=doi:%2210.1/core%22&limit=1") ->
          json(HttpAnswer.Text("""{"results":[{"downloadUrl":"https://core.example.org/core.pdf"}]}""")),
        HttpTransport.Url("https://core.example.org/core.pdf") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      ),
      "api-key = \"env:ZQ_CORE_KEY\"",
      Map(Secret.Ref.ParseText("env:ZQ_CORE_KEY") -> Secret.Resolved("k-secret"))
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/core"))))
    assertEquals(r.file.map(_.source), Some("core"), r.toString)
    assert(!h.log.exists(_.message.value.contains("k-secret")))

  test("oa-core: a downloadUrl behind a challenge is fetched through CORE's own /outputs/<id>/download (#176)"):
    val challenged = StubAnswer(
      HttpAnswer.Code(403),
      HttpAnswer.Body("<html><head><title>Just a moment...</title></head></html>".getBytes(UTF_8)),
      Map(CoreQuota.HeaderName("cf-mitigated") -> CoreQuota.HeaderValue("challenge"))
    )
    val h = load(
      Plugin.Info.Id("oa-core"),
      Map(
        HttpTransport.Url("https://api.core.ac.uk/v3/search/works/?q=doi:%2210.1/cored%22&limit=1") ->
          json(
            HttpAnswer.Text(
              """{"results":[{"downloadUrl":"https://core.ac.uk/download/653682928.pdf",
                |"outputs":["https://api.core.ac.uk/v3/outputs/653682928"]}]}""".stripMargin
            )
          ),
        HttpTransport.Url("https://core.ac.uk/download/653682928.pdf") -> challenged,
        HttpTransport.Url("https://api.core.ac.uk/v3/outputs/653682928/download") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      ),
      "api-key = \"env:ZQ_CORE_KEY\"",
      Map(Secret.Ref.ParseText("env:ZQ_CORE_KEY") -> Secret.Resolved("k-secret"))
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/cored"))))
    assertEquals(r.file.map(_.source), Some("core"), r.toString)
    assertEquals(
      r.requests.map(_.value).drop(1),
      List(
        "GET https://core.ac.uk/download/653682928.pdf",
        "GET https://api.core.ac.uk/v3/outputs/653682928/download"
      )
    )
    assert(!h.log.exists(_.message.value.contains("k-secret")))

  test("oa-core: an API download CORE answers with an error is no copy, and the next output is downloaded"):
    val missing = StubAnswer(
      HttpAnswer.Code(404),
      HttpAnswer.Body("""{"message":"Output with identifier 4105112 not found."}""".getBytes(UTF_8)),
      Map(
        CoreQuota.HeaderName("x-ratelimit-limit") -> CoreQuota.HeaderValue("10"),
        CoreQuota.HeaderName("x-ratelimit-remaining") -> CoreQuota.HeaderValue("10")
      )
    )
    val h = load(
      Plugin.Info.Id("oa-core"),
      Map(
        HttpTransport.Url("https://api.core.ac.uk/v3/search/works/?q=doi:%2210.1/coretwo%22&limit=1") ->
          json(
            HttpAnswer.Text(
              """{"results":[{"outputs":["https://api.core.ac.uk/v3/outputs/4105112",
                |"https://api.core.ac.uk/v3/outputs/610429038"]}]}""".stripMargin
            )
          ),
        HttpTransport.Url("https://api.core.ac.uk/v3/outputs/4105112/download") -> missing,
        HttpTransport.Url("https://api.core.ac.uk/v3/outputs/610429038/download") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      ),
      "api-key = \"env:ZQ_CORE_KEY\"",
      Map(Secret.Ref.ParseText("env:ZQ_CORE_KEY") -> Secret.Resolved("k-secret"))
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/coretwo"))))
    assertEquals(r.file.map(_.source), Some("core"), r.toString)
    assertEquals(
      r.requests.map(_.value).drop(1),
      List(
        "GET https://api.core.ac.uk/v3/outputs/4105112/download",
        "GET https://api.core.ac.uk/v3/outputs/610429038/download"
      )
    )

  test("oa-core: no API download while the downloadUrl gives the PDF"):
    val h = load(
      Plugin.Info.Id("oa-core"),
      Map(
        HttpTransport.Url("https://api.core.ac.uk/v3/search/works/?q=doi:%2210.1/coreok%22&limit=1") ->
          json(HttpAnswer.Text("""{"results":[{"downloadUrl":"https://core.ac.uk/download/1.pdf"}]}""")),
        HttpTransport.Url("https://core.ac.uk/download/1.pdf") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      ),
      "api-key = \"env:ZQ_CORE_KEY\"",
      Map(Secret.Ref.ParseText("env:ZQ_CORE_KEY") -> Secret.Resolved("k-secret"))
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/coreok"))))
    assertEquals(r.file.map(_.source), Some("core"), r.toString)
    assert(!r.requests.exists(_.value.contains("/outputs/")), r.requests.toString)

  test("oa-core with no key at all does not ask CORE, and says which setting would key it"):
    val r = load(Plugin.Info.Id("oa-core")).fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/core"))))
    assertEquals(r.requests, Nil)
    assert(r.answers.exists(_.why.sentence.contains("histmersion.plugins.oa-core.api-key is empty")), r.toString)

  test("oa-landing alone (no index plugin registered): the DOI's DataCite page, no index asked"):
    val h = load(
      Plugin.Info.Id("oa-landing"),
      Map(
        HttpTransport.Url("https://api.datacite.org/dois/10.9999/zq") -> json(
          HttpAnswer.Text("""{"data":{"attributes":{"url":"https://repo.example.ac.uk/item/1"}}}""")
        ),
        HttpTransport.Url("https://repo.example.ac.uk/item/1") -> StubAnswer.text(
          HttpAnswer.Text(
            """<html><head><meta name="citation_pdf_url" content="https://repo.example.ac.uk/item/1.pdf"></head></html>"""
          ),
          CoreQuota.HeaderValue("text/html")
        ),
        HttpTransport.Url("https://repo.example.ac.uk/item/1.pdf") -> StubAnswer.ok(
          HttpAnswer.Body(Pdf),
          CoreQuota.HeaderValue("application/pdf")
        )
      )
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.9999/zq"))))
    assertEquals(r.file.map(_.source), Some("repository"), r.toString)
    assert(!r.requests.exists(u => u.value.contains("unpaywall") || u.value.contains("openalex")), r.requests.toString)

  test("arxiv: the preprint's PDF by its id"):
    val h = load(
      Plugin.Info.Id("arxiv"),
      Map(
        HttpTransport.Url("https://arxiv.org/pdf/2101.00001") -> StubAnswer.ok(
          HttpAnswer.Body(Pdf),
          CoreQuota.HeaderValue("application/pdf")
        )
      )
    )
    assertEquals(h.fetch(WorkKey(arxiv = Some(WorkKey.Arxiv("2101.00001")))).file.map(_.source), Some("arxiv"))

  private val kcFiles = HttpTransport.Url("https://works.hcommons.org/api/records/ab12c-de345/files")
  private val kcPdf = HttpTransport.Url("https://works.hcommons.org/api/records/ab12c-de345/files/main.pdf/content")
  private val kcListing =
    """{"enabled":true,"entries":[{"key":"main.pdf","mimetype":"application/pdf","status":"completed",
      |"links":{"content":"https://works.hcommons.org/api/records/ab12c-de345/files/main.pdf/content"}}]}""".stripMargin

  test("oa-landing: a Knowledge Commons Works DOI is read through the repository's InvenioRDM API (#176)"):
    val h = load(
      Plugin.Info.Id("oa-landing"),
      Map(
        kcFiles -> json(HttpAnswer.Text(kcListing)),
        kcPdf -> StubAnswer.ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      )
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.17613/ab12c-de345"))))
    assertEquals(r.file.map(_.source), Some("repository"), r.toString)
    assertEquals(r.requests.map(_.value).take(2), List(s"GET $kcFiles", s"GET $kcPdf"))

  test("oa-openalex: a location URL that is no valid URL is a miss for that URL, and the next one is tried (#176)"):
    val h = load(
      Plugin.Info.Id("oa-openalex"),
      Map(
        HttpTransport.Url(
          "https://api.openalex.org/works/https://doi.org/10.1/kc?select=id,doi,display_name,publication_year," +
            "authorships,open_access,primary_location,best_oa_location,locations,cited_by_count,is_retracted,type," +
            "abstract_inverted_index,referenced_works"
        ) -> json(
          HttpAnswer.Text(
            """{"open_access":{"oa_url":"https://works.hcommons.org:ab12c-de345"},
              |"locations":[{"pdf_url":"https://zenodo.org/records/1/files/kc.pdf"}]}""".stripMargin
          )
        ),
        HttpTransport.Url("https://zenodo.org/records/1/files/kc.pdf") -> StubAnswer
          .ok(HttpAnswer.Body(Pdf), CoreQuota.HeaderValue("application/pdf"))
      )
    )
    val r = h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/kc"))))
    assertEquals(r.file.map(_.source), Some("openalex"), r.toString)

  test("oa-openalex: a PDF location that answers a web page is the miss's reason, with its URL (#176)"):
    val h = load(
      Plugin.Info.Id("oa-openalex"),
      Map(
        HttpTransport.Url(
          "https://api.openalex.org/works/https://doi.org/10.1/page?select=id,doi,display_name,publication_year," +
            "authorships,open_access,primary_location,best_oa_location,locations,cited_by_count,is_retracted,type," +
            "abstract_inverted_index,referenced_works"
        ) -> json(HttpAnswer.Text("""{"locations":[{"pdf_url":"https://journal.example/article/view/1/2"}]}""")),
        HttpTransport.Url("https://journal.example/article/view/1/2") -> StubAnswer.text(
          HttpAnswer.Text("<!DOCTYPE html><html><head><title>Article</title></head><body>" + ("x" * 2048) + "</body>"),
          CoreQuota.HeaderValue("text/html")
        )
      )
    )
    h.fetch(WorkKey(doi = Some(Doi.applyUnsafe("10.1/page")))).outcome match
      case FetchOutcome.Miss(why) =>
        assertEquals(
          why.sentences.mkString("; "),
          "openalex: openalex's answer at https://journal.example/article/view/1/2 is not a document — a web page, not a PDF"
        )
      case other => fail(other.toString)
