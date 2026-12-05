package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Method, Response, Status, Url}
import com.histmersion.util.plugins.PluginSet
import com.histmersion.util.storage.{Content, Root}
import munit.FunSuite

final class ArchiveOrgKitSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val plugin = Plugin.Info.Id("archive-org")
  private val fetcher = Registry.Id("archive-org")
  private val acquire = PluginHarness.Host("histmersion.acquire.archive-org.url = \"https://archive.org\"")

  private def item(id: String): SourceFetcher.Work =
    FetcherKit.work(archive = Some(SourceFetcher.Work.Archive.of(id)))

  private def json(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))

  private val book = Content.utf8("PK" + "e" * 20480)

  private val listed =
    """{"metadata":{"identifier":"zqbook"},"files":[{"name":"zqbook_text.pdf"},{"name":"zqbook.pdf"},""" +
      """{"name":"zqbook.epub"},{"name":"zqbook.djvu"}]}"""

  private def stubbed(answers: Map[Url, Response], work: SourceFetcher.Work) =
    PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.Stub(answers), kit.site(acquire)) { harness =>
      (harness.status, harness.fetch(fetcher, work).map(FetcherKit.seen), harness.requests)
    }

  test("archive-org registers from the host's acquire settings and asks nothing while it registers"):
    val seen = PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.offline, kit.site(acquire)) { harness =>
      (harness.status, harness.requests)
    }
    assertEquals(seen, Right((PluginSet.Status.Registered, Vector.empty)))

  test("archive-org: no archive identifier is a miss, and nothing is asked"):
    assertEquals(
      stubbed(Map.empty, FetcherKit.work()),
      Right(
        (
          PluginSet.Status.Registered,
          Right(
            FetcherKit.Seen.Missed(
              SourceFetcher.Fetched.Miss(
                SourceFetcher.Absence.NoIdentifier,
                Plugin.Failure.Invalid(Plugin.Failure.Field("archive"))
              )
            )
          ),
          Vector.empty
        )
      )
    )

  test("archive-org: an EPUB first, then a text PDF, then any PDF"):
    val metadata = Url("https://archive.org/metadata/zqbook")
    val epub = Url("https://archive.org/download/zqbook/zqbook.epub")
    val seen = stubbed(Map(metadata -> json(listed), epub -> Response(Status(200), Vector.empty, book)), item("zqbook"))
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("archive_org"),
            Some(SourceFetcher.File.Url("https://archive.org/download/zqbook/zqbook.epub")),
            SourceFetcher.File.Extension("epub"),
            20482
          )
        )
      )
    )
    assertEquals(
      seen.map(_._3),
      Right(Vector(PluginHarness.Request(Method.Get, metadata), PluginHarness.Request(Method.Get, epub)))
    )

  test("archive-org: a lending-only item is refused and never downloaded"):
    val metadata = Url("https://archive.org/metadata/zqlent")
    val lent =
      """{"metadata":{"identifier":"zqlent","access-restricted-item":"true"},"files":[{"name":"zqlent.pdf"}]}"""
    val seen = stubbed(Map(metadata -> json(lent)), item("zqlent"))
    assertEquals(
      seen.map(found => (found._2, found._3)),
      Right(
        (
          Right(
            FetcherKit.Seen.Missed(
              SourceFetcher.Fetched.Refused(
                SourceFetcher.Refusal.LendingOnly,
                Plugin.Failure.Refused(Plugin.Failure.Reason("lending-only"))
              )
            )
          ),
          Vector(PluginHarness.Request(Method.Get, metadata))
        )
      )
    )

  test("archive-org: an item with no EPUB or PDF, or a copy too small to be one, is a miss"):
    val metadata = Url("https://archive.org/metadata/zqbook")
    val djvu = stubbed(Map(metadata -> json("""{"metadata":{},"files":[{"name":"zqbook.djvu"}]}""")), item("zqbook"))
    assertEquals(
      djvu.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound))
        )
      )
    )
    val tiny = stubbed(
      Map(
        metadata -> json(listed),
        Url("https://archive.org/download/zqbook/zqbook.epub") -> Response(
          Status(200),
          Vector.empty,
          Content.utf8("PK")
        )
      ),
      item("zqbook")
    )
    assertEquals(
      tiny.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(
            SourceFetcher.Fetched.Miss(
              SourceFetcher.Absence.Unanswered,
              Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
            )
          )
        )
      )
    )

  test("archive-org: an answer that is not JSON is garbled"):
    val metadata = Url("https://archive.org/metadata/zqbook")
    assertEquals(
      stubbed(Map(metadata -> json("<html>")), item("zqbook")).map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(
            SourceFetcher.Fetched.Miss(
              SourceFetcher.Absence.Unanswered,
              Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
            )
          )
        )
      )
    )

  test("archive-org, recorded: a public-domain Project Gutenberg EPUB (Su Shi, 水調歌頭)"):
    assertEquals(
      kit
        .fetched(
          plugin,
          acquire,
          fetcher,
          item("pgcommunitytexts27123gut"),
          Root("src/test/recordings/archive-org-found")
        ),
      Right(
        (
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("archive_org"),
            Some(SourceFetcher.File.Url("https://archive.org/download/pgcommunitytexts27123gut/pg27123.epub")),
            SourceFetcher.File.Extension("epub"),
            27532
          ),
          Vector(
            PluginHarness.Request(Method.Get, Url("https://archive.org/metadata/pgcommunitytexts27123gut")),
            PluginHarness
              .Request(Method.Get, Url("https://archive.org/download/pgcommunitytexts27123gut/pg27123.epub")),
            PluginHarness.Request(
              Method.Get,
              Url("https://dn721905.ca.archive.org/0/items/pgcommunitytexts27123gut/pg27123.epub")
            )
          )
        )
      )
    )

  test("archive-org, recorded: an identifier archive.org does not hold answers an empty record, a miss"):
    assertEquals(
      kit.fetched(
        plugin,
        acquire,
        fetcher,
        item("zq-histmersion-no-such-item"),
        Root("src/test/recordings/archive-org-missing")
      ),
      Right(
        (
          FetcherKit.Seen.Missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)),
          Vector(PluginHarness.Request(Method.Get, Url("https://archive.org/metadata/zq-histmersion-no-such-item")))
        )
      )
    )
