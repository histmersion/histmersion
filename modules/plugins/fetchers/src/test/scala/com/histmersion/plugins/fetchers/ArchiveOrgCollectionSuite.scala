package com.histmersion
package plugins.fetchers

import domain.kernel.problem.Outcome
import plugin.api.{Plugin, Registry, SourceCollection, SourceFetcher}
import plugin.testkit.{HttpMode, PluginHarness}
import util.http.{Method, Response, Status, Url}
import util.storage.Content

import munit.FunSuite

final class ArchiveOrgCollectionSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val host = PluginHarness.Host("histmersion.acquire.archive-org.url = \"https://archive.org\"")
  private val search = Url(
    "https://archive.org/advancedsearch.php?q=%28zq%29+AND+mediatype%3Atexts&fl%5B%5D=identifier&rows=8&output=json&sort%5B%5D=downloads+desc"
  )
  private val metadata = Url("https://archive.org/metadata/zqbook")
  private val lent = Url("https://archive.org/metadata/zqlent")
  private val download = Url("https://archive.org/download/zqbook/zqbook.epub")
  private val pdf = Url("https://archive.org/download/zqbook/zqbook_text.pdf")
  private def json(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))
  private def answers: Map[Url, Response] = Map(
    search -> json("""{"response":{"docs":[{"identifier":"zqbook"},{"identifier":"zqlent"}]}}"""),
    metadata -> json(
      """{"metadata":{"title":"A Book","creator":"An Author","date":"1901","publisher":"Press","description":"About the book"},"files":[{"name":"zqbook.pdf","format":"PDF","size":"40000"},{"name":"zqbook.epub","format":"EPUB","size":"30000"},{"name":"zqbook_text.pdf","format":"Text PDF","size":"50000"}]}"""
    ),
    lent -> json("""{"metadata":{"title":"Lent","access-restricted-item":"true"},"files":[{"name":"zqlent.pdf"}]}"""),
    download -> Response(Status(200), Vector.empty, Content.utf8("PK" + "e" * 20480)),
    pdf -> Response(Status(200), Vector.empty, Content.utf8("%PDF-1.4" + "p" * 20480))
  )

  test("an item whose metadata is unavailable keeps its search-result stub"):
    val response = json(
      """{"response":{"docs":[{"identifier":"zqbook","title":"A search result","creator":"An Author","year":"1901"}]}}"""
    )
    assertEquals(
      PluginHarness.run(
        Plugin.Info.Id("archive-org"),
        PluginHarness.Block(""),
        HttpMode.Stub(Map(search -> response)),
        kit.site(host)
      ) { harness =>
        val collection =
          harness.collection(Registry.Id("archive-org")).fold(problems => fail(problems.toString), identity)
        val found = collection
          .search(SourceCollection.Query(Some(SourceCollection.Text("zq")), None))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(found.map(_.id), Vector(SourceCollection.Id("zqbook")))
        assertEquals(found.head.metadata.title, Some(SourceFetcher.Work.Title("A search result")))
        assertEquals(found.head.metadata.published, Some(SourceCollection.Value("1901")))
      },
      Right(())
    )

  test("search retains archive metadata, file details, lending restrictions and upstream order"):
    val seen = PluginHarness.run(
      Plugin.Info.Id("archive-org"),
      PluginHarness.Block(""),
      HttpMode.Stub(answers),
      kit.site(host)
    ) { harness =>
      val collection =
        harness.collection(Registry.Id("archive-org")).fold(problems => fail(problems.toString), identity)
      assertEquals(collection.reach, Right(()))
      assertEquals(collection.options.map(_.capabilities), Right(Set(SourceCollection.Capability.Read)))
      val found = collection
        .search(SourceCollection.Query(Some(SourceCollection.Text("zq")), None))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(found.map(_.id), Vector(SourceCollection.Id("zqbook"), SourceCollection.Id("zqlent")))
      assertEquals(found.head.metadata.title, Some(SourceFetcher.Work.Title("A Book")))
      assertEquals(found.head.metadata.authors, Vector(SourceFetcher.Work.Author("An Author")))
      assertEquals(found.head.metadata.published, Some(SourceCollection.Value("1901")))
      assertEquals(
        found.head.files.map(_.bytes),
        Vector(
          Some(SourceCollection.Size(40000L)),
          Some(SourceCollection.Size(30000L)),
          Some(SourceCollection.Size(50000L))
        )
      )
      assertEquals(found.last.access, SourceCollection.Access.LendingOnly)
      assertEquals(harness.requests, Vector(search, metadata, lent).map(PluginHarness.Request(Method.Get, _)))
    }
    assertEquals(seen, Right(()))

  test("originals prefer EPUB, honor an explicit PDF and refuse lending without downloading"):
    assertEquals(
      PluginHarness.run(
        Plugin.Info.Id("archive-org"),
        PluginHarness.Block(""),
        HttpMode.Stub(answers),
        kit.site(host)
      ) { harness =>
        val collection =
          harness.collection(Registry.Id("archive-org")).fold(problems => fail(problems.toString), identity)
        assertEquals(
          collection.original(SourceCollection.Id("zqbook"), Some(SourceFetcher.File.Extension("PDF"))).map(_.url),
          Right(Some(SourceFetcher.File.Url("https://archive.org/download/zqbook/zqbook_text.pdf")))
        )
        assertEquals(
          collection.original(SourceCollection.Id("zqbook"), None).map(_.extension),
          Right(SourceFetcher.File.Extension("epub"))
        )
        assertEquals(
          collection.original(SourceCollection.Id("zqlent"), None).left.map(_.head.outcome),
          Left(Outcome.Refused)
        )
        assertEquals(
          harness.requests,
          Vector(metadata, pdf, metadata, download, lent).map(PluginHarness.Request(Method.Get, _))
        )
      },
      Right(())
    )

  test("invalid ids and empty search queries refuse before HTTP; missing items stay missing"):
    assertEquals(
      PluginHarness.run(Plugin.Info.Id("archive-org"), PluginHarness.Block(""), HttpMode.offline, kit.site(host)) {
        harness =>
          val collection =
            harness.collection(Registry.Id("archive-org")).fold(problems => fail(problems.toString), identity)
          assertEquals(collection.item(SourceCollection.Id("../secret")).left.map(_.head.outcome), Left(Outcome.Usage))
          assertEquals(
            collection.search(SourceCollection.Query(None, None)).left.map(_.head.outcome),
            Left(Outcome.Usage)
          )
          assertEquals(harness.requests, Vector.empty)
      },
      Right(())
    )
