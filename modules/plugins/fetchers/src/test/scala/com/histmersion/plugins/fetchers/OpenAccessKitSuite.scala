package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Method, Response, Status, Url}
import com.histmersion.util.plugins.PluginSet
import com.histmersion.util.storage.{Content, Root}
import munit.FunSuite

final class OpenAccessKitSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val openAlex = Plugin.Info.Id("oa-openalex")
  private val unpaywall = Plugin.Info.Id("oa-unpaywall")
  private val doi = SourceFetcher.Work.Doi("10.1371/journal.pone.0227504")
  private val anonymous = PluginHarness.Host(
    "histmersion.acquire { openalex.url = \"https://api.openalex.org\", " +
      "unpaywall.url = \"https://api.unpaywall.org/v2\" }"
  )
  private val polite = PluginHarness.Host(
    "histmersion.acquire { openalex.url = \"https://api.openalex.org\", " +
      "unpaywall.url = \"https://api.unpaywall.org/v2\", contact-email = \"tests@example.org\" }"
  )

  private val works = Url(
    "https://api.openalex.org/works/doi:10.1371/journal.pone.0227504?select=open_access,best_oa_location,locations"
  )
  private val politeWorks = Url(
    "https://api.openalex.org/works/doi:10.1371/journal.pone.0227504?select=open_access,best_oa_location,locations" +
      "&mailto=tests%40example.org"
  )
  private val record = Url("https://api.unpaywall.org/v2/10.1371/journal.pone.0227504?email=tests%40example.org")
  private val ownRecord = Url("https://api.unpaywall.org/v2/10.1371/journal.pone.0227504?email=own%40example.org")
  private val copy = Url("https://repo.zq.example/a.pdf")
  private val pdf = "%PDF-1.4\n" + "p" * 2048

  private def ok(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))

  private val located = ok(
    """{"open_access":{"oa_url":null},"best_oa_location":{"pdf_url":"https://repo.zq.example/a.pdf","license":"cc-by"},""" +
      """"locations":[{"pdf_url":"https://repo.zq.example/figure.png"}]}"""
  )
  private val unpaywalled = ok(
    """{"best_oa_location":{"url_for_pdf":"https://repo.zq.example/a.pdf","license":"cc-by"}}"""
  )

  private def run(
      plugin: Plugin.Info.Id,
      block: PluginHarness.Block,
      host: PluginHarness.Host,
      answers: Map[Url, Response],
      fetcher: Registry.Id,
      work: SourceFetcher.Work
  ) =
    PluginHarness.run(plugin, block, HttpMode.Stub(answers), kit.site(host)) { harness =>
      (harness.status, harness.fetch(fetcher, work).map(FetcherKit.seen), harness.requests)
    }

  private def foundAt(source: SourceFetcher.File.Source) =
    FetcherKit.Seen.Found(
      source,
      Some(SourceFetcher.File.Url("https://repo.zq.example/a.pdf")),
      SourceFetcher.File.Extension("pdf"),
      pdf.length
    )

  test("oa-openalex: OpenAlex's PDF locations are downloaded by the host; no contact, no mailto"):
    val seen = run(
      openAlex,
      PluginHarness.Block(""),
      anonymous,
      Map(works -> located, copy -> ok(pdf)),
      Registry.Id("openalex"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(
      seen,
      Right(
        (
          PluginSet.Status.Registered,
          Right(foundAt(SourceFetcher.File.Source("openalex"))),
          Vector(works, copy).map(PluginHarness.Request(Method.Get, _))
        )
      )
    )

  test("oa-openalex: the contact address goes as OpenAlex's mailto parameter; a work without a DOI asks nothing"):
    val seen = run(
      openAlex,
      PluginHarness.Block(""),
      polite,
      Map(politeWorks -> located, copy -> ok(pdf)),
      Registry.Id("openalex"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(seen.map(_._3.headOption), Right(Some(PluginHarness.Request(Method.Get, politeWorks))))
    val none = run(openAlex, PluginHarness.Block(""), polite, Map.empty, Registry.Id("openalex"), FetcherKit.work())
    assertEquals(
      none.map(found => (found._2, found._3)),
      Right(
        (
          Right(
            FetcherKit.Seen.Missed(
              SourceFetcher.Fetched
                .Miss(SourceFetcher.Absence.NoIdentifier, Plugin.Failure.Invalid(Plugin.Failure.Field("doi")))
            )
          ),
          Vector.empty
        )
      )
    )

  test("oa-openalex: locations that are no documents, or none, are a miss"):
    val images = ok("""{"best_oa_location":{"pdf_url":"https://repo.zq.example/figure.png"},"locations":[]}""")
    val seen = run(
      openAlex,
      PluginHarness.Block(""),
      anonymous,
      Map(works -> images),
      Registry.Id("openalex"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound))
        )
      )
    )

  test("oa-unpaywall: without a contact address it registers, asks nothing and misses as unconfigured"):
    val seen = run(
      unpaywall,
      PluginHarness.Block(""),
      anonymous,
      Map.empty,
      Registry.Id("unpaywall"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(
      seen,
      Right(
        (
          PluginSet.Status.Registered,
          Right(
            FetcherKit.Seen.Missed(
              SourceFetcher.Fetched.Miss(
                SourceFetcher.Absence.Unconfigured,
                Plugin.Failure.Invalid(Plugin.Failure.Field("contact-email"))
              )
            )
          ),
          Vector.empty
        )
      )
    )

  test("oa-unpaywall: the host's contact address, or the plugin's own over it, goes as Unpaywall's email parameter"):
    val shared = run(
      unpaywall,
      PluginHarness.Block(""),
      polite,
      Map(record -> unpaywalled, copy -> ok(pdf)),
      Registry.Id("unpaywall"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(
      shared,
      Right(
        (
          PluginSet.Status.Registered,
          Right(foundAt(SourceFetcher.File.Source("unpaywall"))),
          Vector(record, copy).map(PluginHarness.Request(Method.Get, _))
        )
      )
    )
    val own = run(
      unpaywall,
      PluginHarness.Block("contact-email = \"own@example.org\""),
      polite,
      Map(ownRecord -> unpaywalled, copy -> ok(pdf)),
      Registry.Id("unpaywall"),
      FetcherKit.work(doi = Some(doi))
    )
    assertEquals(own.map(_._3.headOption), Right(Some(PluginHarness.Request(Method.Get, ownRecord))))

  test("oa-openalex, recorded: a CC BY article's open copy on its publisher's site, downloaded by the host"):
    val seen = kit.fetched(
      openAlex,
      anonymous,
      Registry.Id("openalex"),
      FetcherKit.work(doi = Some(doi)),
      Root("src/test/recordings/openalex-found")
    )
    assertEquals(
      seen.map(_._1),
      Right(
        FetcherKit.Seen.Found(
          SourceFetcher.File.Source("openalex"),
          Some(
            SourceFetcher.File.Url(
              "https://journals.plos.org/plosone/article/file?id=10.1371/journal.pone.0227504&type=printable"
            )
          ),
          SourceFetcher.File.Extension("pdf"),
          278779
        )
      )
    )
    assertEquals(
      seen.map(_._2),
      Right(
        Vector(
          PluginHarness.Request(Method.Get, works),
          PluginHarness.Request(
            Method.Get,
            Url("https://journals.plos.org/plosone/article/file?id=10.1371/journal.pone.0227504&type=printable")
          )
        )
      )
    )
