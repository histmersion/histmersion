package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Method, Response, Status, Url}
import com.histmersion.util.plugins.PluginSet
import com.histmersion.util.storage.{Content, Root}
import java.security.MessageDigest
import java.util.HexFormat
import munit.FunSuite

final class PmcKitSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val plugin = Plugin.Info.Id("pmc")
  private val pdfs = Registry.Id("pmc")
  private val texts = Registry.Id("pmc-text")
  private val acquire = PluginHarness.Host(
    "histmersion.acquire { europepmc.url = \"https://www.ebi.ac.uk/europepmc/webservices/rest\", " +
      "pmc-dataset.url = \"https://pmc-oa-opendata.s3.amazonaws.com\" }"
  )

  private val doi = SourceFetcher.Work.Doi("10.1371/journal.pone.0227504")
  private val search = Url(
    "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=DOI%3A%2210.1371%2Fjournal.pone.0227504%22" +
      "&resultType=core&format=json&pageSize=5"
  )
  private val listing =
    Url("https://pmc-oa-opendata.s3.amazonaws.com/?list-type=2&prefix=metadata/PMC6936844.")
  private val metadata = Url("https://pmc-oa-opendata.s3.amazonaws.com/metadata/PMC6936844.1.json")
  private val pdfCopy = Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.pdf")
  private val xmlCopy = Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.xml")
  private val rendered = Url("https://europepmc.org/articles/PMC6936844?pdf=render")
  private val dataset: Vector[PluginHarness.Request] =
    Vector(search, listing, metadata).map(PluginHarness.Request(Method.Get, _))

  private val pdf = "%PDF-1.4\n" + "p" * 2048
  private val jats = "<?xml version=\"1.0\"?>\n<article><front/></article>"

  private def ok(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))

  private def md5(text: String): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("MD5").digest(text.getBytes("UTF-8")))

  private def found(pdfLinks: Boolean): Response =
    val link =
      """{"availabilityCode":"F","documentStyle":"pdf","url":"https://europepmc.org/articles/PMC6936844?pdf=render"}"""
    ok(
      """{"resultList":{"result":[{"doi":"10.1371/journal.pone.0227504","pmcid":"PMC6936844",""" +
        s""""fullTextUrlList":{"fullTextUrl":[${if pdfLinks then link else ""}]}}]}}"""
    )

  private def record(pdfMd5: Option[String], xmlMd5: Option[String]): Response =
    def s3(name: String, md5: Option[String]) =
      s"s3://pmc-oa-opendata/PMC6936844.1/$name${md5.fold("")(sum => s"?md5=$sum")}"
    ok(
      s"""{"pmcid":"PMC6936844","license_code":"CC BY",""" +
        pdfMd5.fold("")(sum => s""""pdf_url":"${s3("PMC6936844.1.pdf", Some(sum))}",""") +
        s""""xml_url":"${s3("PMC6936844.1.xml", xmlMd5)}"}"""
    )

  private val listed = ok(
    "<ListBucketResult><Contents><Key>metadata/PMC6936844.1.json</Key></Contents></ListBucketResult>"
  )

  private def stubbed(answers: Map[Url, Response], fetcher: Registry.Id, work: SourceFetcher.Work) =
    PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.Stub(answers), kit.site(acquire)) { harness =>
      (harness.status, harness.fetch(fetcher, work).map(FetcherKit.seen), harness.requests)
    }

  private def missed(fetched: SourceFetcher.Fetched) = Right(FetcherKit.Seen.Missed(fetched))

  test("pmc registers both its fetchers from the host's acquire settings, asking nothing"):
    val seen = PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.offline, kit.site(acquire)) { harness =>
      (harness.status, harness.requests)
    }
    assertEquals(seen, Right((PluginSet.Status.Registered, Vector.empty)))

  test("pmc: a work with neither DOI nor PMCID is a miss, and nothing is asked"):
    val seen = stubbed(Map.empty, pdfs, FetcherKit.work())
    assertEquals(
      seen.map(found => (found._2, found._3)),
      Right(
        (
          missed(
            SourceFetcher.Fetched.Miss(
              SourceFetcher.Absence.NoIdentifier,
              Plugin.Failure.Invalid(Plugin.Failure.Field("doi"))
            )
          ),
          Vector.empty
        )
      )
    )

  test("pmc: the dataset's PDF, checked against its MD5, with the record's licence"):
    val answers =
      Map(
        search -> found(pdfLinks = true),
        listing -> listed,
        metadata -> record(pdfMd5 = Some(md5(pdf)), xmlMd5 = None),
        pdfCopy -> ok(pdf)
      )
    val seen = stubbed(answers, pdfs, FetcherKit.work(doi = Some(doi)))
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("pmc"),
            Some(SourceFetcher.File.Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.pdf")),
            SourceFetcher.File.Extension("pdf"),
            pdf.length
          )
        )
      )
    )
    assertEquals(
      seen.map(_._3),
      Right(Vector(search, listing, metadata, pdfCopy).map(PluginHarness.Request(Method.Get, _)))
    )

  test("pmc: a copy that does not match its MD5 is no copy"):
    val answers =
      Map(
        search -> found(pdfLinks = false),
        listing -> listed,
        metadata -> record(pdfMd5 = Some(md5("other")), xmlMd5 = None),
        pdfCopy -> ok(pdf)
      )
    assertEquals(
      stubbed(answers, pdfs, FetcherKit.work(doi = Some(doi))).map(_._2),
      Right(
        missed(
          SourceFetcher.Fetched
            .Miss(SourceFetcher.Absence.Unanswered, Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        )
      )
    )

  test("pmc: without a PDF in the dataset, Europe PMC's free PDF links are downloaded by the host"):
    val answers =
      Map(
        search -> found(pdfLinks = true),
        listing -> listed,
        metadata -> record(pdfMd5 = None, xmlMd5 = None),
        rendered -> ok(pdf)
      )
    val seen = stubbed(answers, pdfs, FetcherKit.work(doi = Some(doi)))
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("europepmc"),
            Some(SourceFetcher.File.Url("https://europepmc.org/articles/PMC6936844?pdf=render")),
            SourceFetcher.File.Extension("pdf"),
            pdf.length
          )
        )
      )
    )
    assertEquals(seen.map(_._3.last), Right(PluginHarness.Request(Method.Get, rendered)))

  test("pmc: a known PMCID without a DOI goes to the dataset alone; nothing anywhere is a miss"):
    val seen = stubbed(
      Map(listing -> listed, metadata -> record(pdfMd5 = None, xmlMd5 = None)),
      pdfs,
      FetcherKit.work(pmcid = Some(SourceFetcher.Work.Pmcid("pmc6936844")))
    )
    assertEquals(
      seen.map(found => (found._2, found._3)),
      Right(
        (
          missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)),
          Vector(listing, metadata).map(PluginHarness.Request(Method.Get, _))
        )
      )
    )

  test("pmc-text: the dataset's JATS XML; one that is no JATS article is no copy"):
    val answers =
      Map(
        search -> found(pdfLinks = false),
        listing -> listed,
        metadata -> record(pdfMd5 = None, xmlMd5 = Some(md5(jats))),
        xmlCopy -> ok(jats)
      )
    assertEquals(
      stubbed(answers, texts, FetcherKit.work(doi = Some(doi))).map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("pmc"),
            Some(SourceFetcher.File.Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.xml")),
            SourceFetcher.File.Extension("xml"),
            jats.length
          )
        )
      )
    )
    val html = "<html><body>no</body></html>"
    val wrong = answers.updated(metadata, record(pdfMd5 = None, xmlMd5 = Some(md5(html)))).updated(xmlCopy, ok(html))
    assertEquals(
      stubbed(wrong, texts, FetcherKit.work(doi = Some(doi))).map(_._2),
      Right(
        missed(
          SourceFetcher.Fetched
            .Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        )
      )
    )

  test("pmc, recorded: a CC BY article's PDF from the PMC dataset (PLoS ONE 14(12):e0227504)"):
    assertEquals(
      kit.fetched(plugin, acquire, pdfs, FetcherKit.work(doi = Some(doi)), Root("src/test/recordings/pmc-found")),
      Right(
        (
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("pmc"),
            Some(SourceFetcher.File.Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.pdf")),
            SourceFetcher.File.Extension("pdf"),
            278779
          ),
          dataset :+ PluginHarness.Request(Method.Get, pdfCopy)
        )
      )
    )

  test("pmc-text, recorded: the same article's JATS XML"):
    assertEquals(
      kit.fetched(plugin, acquire, texts, FetcherKit.work(doi = Some(doi)), Root("src/test/recordings/pmc-text-found")),
      Right(
        (
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("pmc"),
            Some(SourceFetcher.File.Url("https://pmc-oa-opendata.s3.amazonaws.com/PMC6936844.1/PMC6936844.1.xml")),
            SourceFetcher.File.Extension("xml"),
            19044
          ),
          dataset :+ PluginHarness.Request(Method.Get, xmlCopy)
        )
      )
    )

  test("pmc, recorded: a DOI Europe PMC does not know is a miss after one search"):
    val unknown = SourceFetcher.Work.Doi("10.9999/zq-histmersion-no-such-work")
    assertEquals(
      kit.fetched(plugin, acquire, pdfs, FetcherKit.work(doi = Some(unknown)), Root("src/test/recordings/pmc-missing")),
      Right(
        (
          FetcherKit.Seen.Missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)),
          Vector(
            PluginHarness.Request(
              Method.Get,
              Url(
                "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=DOI%3A%2210.9999%2Fzq-histmersion-no-such-work%22" +
                  "&resultType=core&format=json&pageSize=5"
              )
            )
          )
        )
      )
    )
