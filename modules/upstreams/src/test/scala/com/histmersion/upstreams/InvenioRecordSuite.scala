package com.histmersion
package upstreams

import com.histmersion.util.json.RawJson
import com.histmersion.domain.library.acquisition.LandingSettings
import com.histmersion.upstreams.europepmc.EuropePmcHit
import com.histmersion.upstreams.landing.{InvenioRecord, RepositoryLanding}
import com.histmersion.upstreams.parse.AcquireParse

class InvenioRecordSuite extends munit.FunSuite:

  private val KcWorks = LandingSettings.InvenioRepositories("works.hcommons.org=10.17613").repositories

  private def recordOf(locator: String): Option[InvenioRecord.Id] =
    InvenioRecord.of(InvenioRecord.Locator(s"$locator"), KcWorks).map(_.id)

  private def fixture(name: String) =
    RawJson
      .parse(scala.io.Source.fromResource(s"acquire/$name").mkString)
      .fold(e => throw IllegalArgumentException(e), identity)

  test("the configured repositories: host=DOI prefix, comma-separated, malformed entries left out"):
    assertEquals(
      LandingSettings
        .InvenioRepositories(" Works.HCommons.org=10.17613 , broken, =10.1, zenodo.example= ")
        .repositories,
      List(
        InvenioRecord.Repository(
          InvenioRecord.Repository.Host("works.hcommons.org"),
          InvenioRecord.Repository.DoiPrefix("10.17613")
        )
      )
    )
    assertEquals(LandingSettings.InvenioRepositories("").repositories, Nil)

  test("a record is named by its DOI, its doi.org link, its record page or OpenAlex's host:id form (#176)"):
    val id = Some(InvenioRecord.Id("29rwf-qnx05"))
    assertEquals(recordOf("10.17613/29rwf-qnx05"), id)
    assertEquals(recordOf("https://doi.org/10.17613/29RWF-QNX05"), id)
    assertEquals(recordOf("https://works.hcommons.org/records/29rwf-qnx05"), id)
    assertEquals(recordOf("https://works.hcommons.org/api/records/29rwf-qnx05/files"), id)
    assertEquals(recordOf("https://works.hcommons.org:29rwf-qnx05"), id)

  test("anything else is no record: another prefix, another host, a page that is not a record"):
    assertEquals(recordOf("10.5281/zenodo.123"), None)
    assertEquals(recordOf("https://doi.org/10.17613/x/y"), None)
    assertEquals(recordOf("https://elsewhere.example/records/29rwf-qnx05"), None)
    assertEquals(recordOf("https://works.hcommons.org/search?q=x"), None)
    assertEquals(recordOf("https://works.hcommons.org:443/files/1"), None)
    assertEquals(recordOf("10.17613/plainword"), None)

  test("the record's files are listed by its API"):
    assertEquals(
      InvenioRecord.of(InvenioRecord.Locator("10.17613/29rwf-qnx05"), KcWorks).map(_.filesUrl),
      Some(RepositoryLanding.Candidate.Url("https://works.hcommons.org/api/records/29rwf-qnx05/files"))
    )

  test("a recorded file listing gives its PDF's content link and MD5"):
    assertEquals(
      RepositoryLanding.invenioFiles(fixture("invenio_kcworks_files.json")),
      List(
        RepositoryLanding.ZenodoFile(
          RepositoryLanding.ZenodoFile.Url(
            "https://works.hcommons.org/api/records/29rwf-qnx05/files/Shemsu_Hor_Hypothesis.pdf/content"
          ),
          Some(RepositoryLanding.ZenodoFile.Md5("7be8946dcd213fb59814ec39bca87c8d"))
        )
      )
    )

  test("a listing with files switched off, or only non-PDF or unfinished files, gives none"):
    def listing(text: String) = RawJson.parse(text).fold(e => throw IllegalArgumentException(e), identity)
    assertEquals(RepositoryLanding.invenioFiles(listing("""{"enabled":false,"entries":[]}""")), Nil)
    assertEquals(
      RepositoryLanding.invenioFiles(
        listing(
          """{"enabled":true,"entries":[
            |{"key":"cover.jpg","mimetype":"image/jpeg","status":"completed","links":{"content":"https://h/c.jpg/content"}},
            |{"key":"text.pdf","mimetype":"application/pdf","status":"pending","links":{"content":"https://h/t.pdf/content"}}
            |]}""".stripMargin
        )
      ),
      Nil
    )

  test("an image location is not asked as a PDF: OpenAlex's PDF links and Unpaywall's skip it (#176)"):
    val json = RawJson
      .parse(
        """{"open_access":{"oa_url":"https://repo.example.org/file/1/GilgFolioSoc.jpg"},
          |"best_oa_location":{"pdf_url":"https://repo.example.org/file/1/Scan.PNG?download=1"},
          |"locations":[{"pdf_url":"https://repo.example.org/file/2/chapter.pdf"}],
          |"oa_locations":[{"url_for_pdf":"https://repo.example.org/file/3/plate.tiff"},
          |{"url_for_pdf":"https://repo.example.org/file/4/chapter.pdf"}]}""".stripMargin
      )
      .fold(e => throw IllegalArgumentException(e), identity)
    assertEquals(
      AcquireParse.openalexPdfUrls(json),
      List(EuropePmcHit.PdfUrls("https://repo.example.org/file/2/chapter.pdf"))
    )
    assertEquals(
      AcquireParse.unpaywall(json)._1,
      List(RepositoryLanding.Candidate.Url("https://repo.example.org/file/4/chapter.pdf"))
    )

  test("an image location is no landing page either"):
    val json = RawJson
      .parse(
        """{"best_oa_location":{"is_oa":true,"landing_page_url":"https://repo.example.org/file/1/GilgFolioSoc.jpg"},
          |"locations":[{"is_oa":true,"landing_page_url":"https://repo.example.org/item/1"}]}""".stripMargin
      )
      .fold(e => throw IllegalArgumentException(e), identity)
    assertEquals(
      RepositoryLanding.openalexCandidates(json).map(_.url),
      List(RepositoryLanding.Candidate.Url("https://repo.example.org/item/1"))
    )
