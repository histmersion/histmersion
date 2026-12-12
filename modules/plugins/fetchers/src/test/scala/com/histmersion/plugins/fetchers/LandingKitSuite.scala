package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, Registry, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Header, Response, Status, Url}
import com.histmersion.util.plugins.{FetchOutcome, PluginSet}
import com.histmersion.util.storage.Content
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.HexFormat
import munit.FunSuite
import scala.io.Source

final class LandingKitSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val plugin = Plugin.Info.Id("oa-landing")
  private val work = FetcherKit.work(doi = Some(SourceFetcher.Work.Doi("10.1234/landing")))
  private val alex = Url(
    "https://api.openalex.org/works/doi:10.1234/landing?select=open_access,best_oa_location,locations"
  )
  private val datacite = Url("https://api.datacite.org/dois/10.1234/landing")
  private val handle = Url("https://doi.org/api/handles/10.1234/landing?type=URL")
  private val page = Url("https://custom.zq.example/item/1")
  private val copy = Url("https://custom.zq.example/copy.pdf?download=1&open=1")
  private val pdf = "%PDF-1.4\n" + "p" * 2048
  private val root = """histmersion.acquire {
    openalex.url = "https://api.openalex.org"
    unpaywall.url = "https://api.unpaywall.org/v2"
    datacite.url = "https://api.datacite.org"
    doi-handles.url = "https://doi.org/api/handles"
    zenodo.url = "https://zenodo.org"
    landing {
      enabled = true
      max-pages = 4
      max-head-bytes = 400000
      allow-hosts = "custom.zq.example"
      deny-hosts = "denied.zq.example"
      deny-hosts-extra = "extra-denied.zq.example"
      academic-host-words = "repository,eprints,uni-"
      generators = "dspace,eprints"
      deny-generators = "open journal systems"
      deny-host-words = "press,journals"
      oa-publisher-hosts = "publisher.zq.example"
      invenio-repositories = "https://invenio.zq.example=10.7777"
    }
  }
  histmersion.plugins.oa-unpaywall.enabled = false
  """

  private def ok(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))
  private def fixture(name: String): Response =
    val source = Source.fromResource(s"landing/$name")
    try ok(source.mkString)
    finally source.close()
  private def location(url: String, kind: String, open: Boolean = true): Response =
    ok(s"""{"best_oa_location":{"landing_page_url":"$url","source":{"type":"$kind"},"is_oa":$open},"locations":[]}""")
  private def run(
      answers: Map[Url, Response],
      extra: String = "",
      requested: SourceFetcher.Work = work,
      block: PluginHarness.Block = PluginHarness.Block("")
  ) =
    PluginHarness.run(plugin, block, HttpMode.Stub(answers), kit.site(PluginHarness.Host.of(root + extra))) { harness =>
      (
        harness.status,
        harness.fetch(Registry.Id("landing"), requested).map(FetcherKit.seen),
        harness.requests.map(_.url)
      )
    }
  private def found(url: String, source: String) =
    Right(
      Right(
        FetcherKit.Seen.Found(
          SourceFetcher.File.Source.of(source),
          Some(SourceFetcher.File.Url.lift.rewrapped(Http.Url.of(url))),
          SourceFetcher.File.Extension("pdf"),
          pdf.length
        )
      )
    )

  test("a custom allow-host is read by the host and its citation PDF is downloaded through Elsewhere"):
    val seen = run(
      Map(
        alex -> location(url = "https://custom.zq.example/item/1", kind = "unknown"),
        page -> fixture("repository.html"),
        copy -> ok(pdf)
      )
    )
    assertEquals(seen.map(_._1), Right(PluginSet.Status.Registered))
    assertEquals(
      seen.map(_._2),
      found(url = "https://custom.zq.example/copy.pdf?download=1&open=1", source = "repository")
    )
    assertEquals(seen.map(_._3), Right(Vector(alex, page, copy)))

  test("allow-hosts classifies pages and subdomains; unrelated pages without repository evidence are skipped"):
    val unknown = Url("https://unknown.zq.example/item/1")
    val seen =
      run(
        Map(
          alex -> location(url = "https://unknown.zq.example/item/1", kind = "unknown"),
          unknown -> fixture("repository.html")
        )
      )
    assert(!seen.toOption.toVector.flatMap(_._3).contains(Url("https://unknown.zq.example/copy.pdf?download=1&open=1")))
    val admitted = run(
      Map(
        alex -> location(url = "https://unknown.zq.example/item/1", kind = "unknown"),
        unknown -> fixture("repository.html"),
        Url("https://unknown.zq.example/copy.pdf?download=1&open=1") -> ok(pdf)
      ),
      "\nhistmersion.acquire.landing.allow-hosts = \"unknown.zq.example\"\n"
    )
    assertEquals(
      admitted.map(_._2),
      found(url = "https://unknown.zq.example/copy.pdf?download=1&open=1", source = "repository")
    )

  test("explicit and additional denies win over an allow-host and the index without reading the page"):
    Vector("denied.zq.example", "extra-denied.zq.example").foreach { host =>
      val url = s"https://$host/item/1"
      val seen = run(
        Map(
          alex -> location(url = url, kind = "repository"),
          Url.lift.rewrapped(Http.Url.of(url)) -> fixture("repository.html")
        ),
        s"\nhistmersion.acquire.landing.allow-hosts = \"$host\"\n"
      )
      assertEquals(seen.map(_._3), Right(Vector(alex, datacite)))
    }

  test("a publisher requires an open index location and the approved publisher list"):
    val publisher = Url("https://publisher.zq.example/article/12")
    val download = Url("https://publisher.zq.example/article/download/12/34")
    val web = Map(
      alex -> location(url = "https://publisher.zq.example/article/12", kind = "journal"),
      publisher -> fixture("publisher.html"),
      download -> ok(pdf)
    )
    val seen = run(web)
    assertEquals(
      seen.map(_._2),
      found(url = "https://publisher.zq.example/article/download/12/34", source = "publisher")
    )
    assertEquals(seen.map(_._3), Right(Vector(alex, publisher, download)))
    val closed =
      run(web.updated(alex, location(url = "https://publisher.zq.example/article/12", kind = "journal", open = false)))
    assertEquals(closed.map(_._3), Right(Vector(alex, datacite)))

  test("disabled peers supply no index and DOI.org is never followed blindly"):
    val seen = run(
      Map(alex -> location(url = "https://custom.zq.example/item/1", kind = "repository")),
      "\nhistmersion.plugins.oa-openalex.enabled = false\n"
    )
    assertEquals(seen.map(_._3), Right(Vector(datacite)))

  test("a peer whose registration failed supplies no index"):
    val seen = run(Map.empty, "\nhistmersion.plugins.oa-openalex.enabled = \"not-a-boolean\"\n")
    assertEquals(seen.map(_._3), Right(Vector(datacite)))

  test("a DataCite fallback can recover after a host copy fails"):
    val fallback = Url("https://custom.zq.example/item/2")
    val seen = run(
      Map(
        alex -> location(url = "https://custom.zq.example/item/1", kind = "repository"),
        page -> ok("<meta name=citation_pdf_url content='/missing.pdf'>"),
        datacite -> ok("""{"data":{"attributes":{"url":"https://custom.zq.example/item/2"}}}"""),
        fallback -> fixture("repository.html"),
        copy -> ok(pdf)
      )
    )
    assertEquals(
      seen.map(_._2),
      found(url = "https://custom.zq.example/copy.pdf?download=1&open=1", source = "repository")
    )
    assertEquals(
      seen.map(_._3),
      Right(Vector(alex, page, Url("https://custom.zq.example/missing.pdf"), datacite, fallback, copy))
    )

  test("DOI handle resolution is used only for open approved publisher locations"):
    val publisher = Url("https://publisher.zq.example/article/12")
    val download = Url("https://publisher.zq.example/article/download/12/34")
    val web = Map(
      alex -> location(url = "https://doi.org/10.1234/landing", kind = "journal"),
      handle -> ok("""{"values":[{"type":"URL","data":{"value":"https://publisher.zq.example/article/12"}}]}"""),
      publisher -> fixture("publisher.html"),
      download -> ok(pdf)
    )
    assertEquals(
      run(web).map(_._2),
      found(url = "https://publisher.zq.example/article/download/12/34", source = "publisher")
    )
    assertEquals(
      run(web.updated(alex, location(url = "https://doi.org/10.1234/landing", kind = "journal", open = false)))
        .map(_._3),
      Right(Vector(alex, datacite))
    )

  test("disabled landing, zero page allowance and a missing DOI send no requests"):
    Vector("\nhistmersion.acquire.landing.enabled = false\n", "\nhistmersion.acquire.landing.max-pages = 0\n").foreach(
      extra => assertEquals(run(Map.empty, extra).map(_._3), Right(Vector.empty))
    )
    assertEquals(run(Map.empty, requested = FetcherKit.work()).map(_._3), Right(Vector.empty))

  test("the page limit also bounds the DataCite fallback"):
    val first = Url("https://custom.zq.example/item/1")
    val second = Url("https://custom.zq.example/item/2")
    val seen = run(
      Map(
        alex -> ok(
          """{"locations":[{"landing_page_url":"https://custom.zq.example/item/1","source":{"type":"repository"}},{"landing_page_url":"https://custom.zq.example/item/2","source":{"type":"repository"}}]}"""
        ),
        first -> ok("<html>no PDF</html>"),
        second -> fixture("repository.html"),
        copy -> ok(pdf)
      ),
      "\nhistmersion.acquire.landing.max-pages = 1\n"
    )
    assertEquals(seen.map(_._3), Right(Vector(alex, first)))

  test("Unpaywall is asked only when registered, using its own contact over the shared one"):
    val record = Url("https://api.unpaywall.org/v2/10.1234/landing?email=own%40example.org")
    val web = Map(
      record -> ok(
        """{"best_oa_location":{"url_for_landing_page":"https://custom.zq.example/item/1","host_type":"repository"}}"""
      ),
      page -> fixture("repository.html"),
      copy -> ok(pdf)
    )
    val extra = """
histmersion.plugins.oa-openalex.enabled = false
      histmersion.plugins.oa-unpaywall { enabled = true, contact-email = "own@example.org" }
      histmersion.acquire.contact-email = "shared@example.org"
      """
    val seen = run(web, extra)
    assertEquals(
      seen.map(_._2),
      found(url = "https://custom.zq.example/copy.pdf?download=1&open=1", source = "repository")
    )
    assertEquals(seen.map(_._3), Right(Vector(record, page, copy)))

  test("a real host chain reuses the OpenAlex reply and starts fresh for the next work"):
    val answer = ok(
      """{"best_oa_location":{"pdf_url":"https://custom.zq.example/item/1","landing_page_url":"https://custom.zq.example/item/1","source":{"type":"repository"}},"locations":[]}"""
    )
    val seen = PluginHarness.run(
      plugin,
      PluginHarness.Block(""),
      HttpMode.Stub(Map(alex -> answer, page -> fixture("repository.html"), copy -> ok(pdf))),
      kit.site(PluginHarness.Host.of(root))
    ) { harness =>
      val order = Vector(Registry.Id("openalex"), Registry.Id("landing"))
      val first = harness.acquire(order, work)
      val second = harness.acquire(order, work)
      (first, second, harness.requests.count(_.url == alex))
    }
    assertEquals(seen.map(_._3), Right(2))
    seen.foreach { (first, second, _) =>
      Vector(first, second).foreach {
        case FetchOutcome.Found(by, _, _)    => assertEquals(by, Registry.Id("landing"))
        case other @ FetchOutcome.Missing(_) => fail(other.toString)
      }
    }

  test("Zenodo open PDF checksums are verified by the host; restricted files are not downloaded"):
    val api = Url("https://zenodo.org/api/records/123")
    val file = Url("https://files.zq.example/paper.pdf")
    val sum = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(pdf.getBytes(StandardCharsets.UTF_8)))
    def record(right: String, md5: String) = ok(
      s"""{"metadata":{"access_right":"$right"},"files":[{"key":"paper.pdf","checksum":"md5:$md5","links":{"self":"https://files.zq.example/paper.pdf"}}]}"""
    )
    val requested = FetcherKit.work(doi = Some(SourceFetcher.Work.Doi("10.5281/zenodo.123")))
    val extra = "\nhistmersion.plugins.oa-openalex.enabled = false\n"
    assertEquals(
      run(Map(api -> record(right = "open", md5 = sum), file -> ok(pdf)), extra, requested).map(_._2),
      found(url = "https://files.zq.example/paper.pdf", source = "zenodo")
    )
    assertEquals(
      run(Map(api -> record(right = "restricted", md5 = sum), file -> ok(pdf)), extra, requested).map(_._3),
      Right(Vector(api, Url("https://api.datacite.org/dois/10.5281/zenodo.123")))
    )
    assert(
      !run(Map(api -> record(right = "open", md5 = "wrong"), file -> ok(pdf)), extra, requested).toOption
        .exists(_._2.toOption.exists {
          case FetcherKit.Seen.Found(_, _, _, _) => true
          case FetcherKit.Seen.Missed(_)         => false
        })
    )

  test("configured Invenio repositories use their public file API and leave downloads to the host"):
    val api = Url("https://invenio.zq.example/api/records/aa-bb/files")
    val file = Url("https://files.zq.example/paper.pdf")
    val record = ok(
      """{"enabled":true,"entries":[{"key":"paper.pdf","status":"completed","links":{"content":"https://files.zq.example/paper.pdf"}}]}"""
    )
    val requested = FetcherKit.work(doi = Some(SourceFetcher.Work.Doi("10.7777/aa-bb")))
    assertEquals(
      run(Map(api -> record, file -> ok(pdf)), "\nhistmersion.plugins.oa-openalex.enabled = false\n", requested)
        .map(_._2),
      found(url = "https://files.zq.example/paper.pdf", source = "repository")
    )

  test("relative citations use the final page URL after a public redirect"):
    val next = Url("https://custom.zq.example/moved/1")
    val redirect =
      Response(Status(302), Vector(Header(Header.Name("Location"), Header.Value("/moved/1"))), Content.utf8(""))
    val seen = run(
      Map(
        alex -> location(url = "https://custom.zq.example/item/1", kind = "repository"),
        page -> redirect,
        next -> ok("<meta name=citation_pdf_url content='paper.pdf'>"),
        Url("https://custom.zq.example/moved/paper.pdf") -> ok(pdf)
      )
    )
    assertEquals(seen.map(_._2), found(url = "https://custom.zq.example/moved/paper.pdf", source = "repository"))

  test("bot protection is a miss; arbitrary anchors are never followed"):
    val seen = run(
      Map(
        alex -> location(url = "https://custom.zq.example/item/1", kind = "repository"),
        page -> ok("<html><title>Verify your browser</title><a href='/download.pdf'>PDF</a></html>")
      )
    )
    assertEquals(seen.map(_._3), Right(Vector(alex, page, datacite)))

  test("a page refusal or throttle survives the metadata fallback"):
    val refused = run(
      Map(
        alex -> location(url = "https://custom.zq.example/item/1", kind = "repository"),
        page -> Response(Status(403), Vector.empty, Content.utf8("denied"))
      )
    )
    assert(refused.toOption.exists(_._2.toOption.exists {
      case FetcherKit.Seen.Missed(SourceFetcher.Fetched.Refused(SourceFetcher.Refusal.BotChallenge, _)) => true
      case FetcherKit.Seen.Missed(_) | FetcherKit.Seen.Found(_, _, _, _)                                => false
    }))
    val limited =
      Response(Status(429), Vector(Header(Header.Name("Retry-After"), Header.Value("60"))), Content.utf8("slow down"))
    val throttled =
      run(Map(alex -> location(url = "https://custom.zq.example/item/1", kind = "repository"), page -> limited))
    assert(throttled.toOption.exists(_._2.toOption.exists {
      case FetcherKit.Seen.Missed(
            SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, Plugin.Failure.RateLimited(Some(seconds), _))
          ) =>
        seconds == Plugin.Failure.Seconds(60L)
      case FetcherKit.Seen.Missed(_) | FetcherKit.Seen.Found(_, _, _, _) => false
    }))

  test("changing an upstream URL cannot widen the plugin's fixed grants"):
    val seen = run(Map.empty, "\nhistmersion.acquire.openalex.url = \"https://mirror.zq.example\"\n")
    assertEquals(seen.map(_._3), Right(Vector(datacite)))

  test("a configured Zenodo mirror remains subject to fixed grants for indexed records"):
    val seen = run(
      Map(alex -> location(url = "https://zenodo.org/records/123", kind = "repository")),
      "\nhistmersion.acquire.zenodo.url = \"https://mirror.zq.example\"\n"
    )
    assertEquals(seen.map(_._3), Right(Vector(alex, datacite)))

  test("Zenodo DOI and index aliases share one record lookup and one page slot"):
    val requested = FetcherKit.work(doi = Some(SourceFetcher.Work.Doi("10.5281/zenodo.123")))
    val api = Url("https://zenodo.org/api/records/123")
    val indexed =
      Url("https://api.openalex.org/works/doi:10.5281/zenodo.123?select=open_access,best_oa_location,locations")
    val seen = run(
      Map(
        api -> ok("{\"metadata\":{\"access_right\":\"restricted\"}}"),
        indexed -> location(url = "https://zenodo.org/records/123", kind = "repository")
      ),
      "\nhistmersion.acquire.landing.max-pages = 2\n",
      requested
    )
    assertEquals(seen.map(_._3), Right(Vector(api, indexed, Url("https://api.datacite.org/dois/10.5281/zenodo.123"))))
