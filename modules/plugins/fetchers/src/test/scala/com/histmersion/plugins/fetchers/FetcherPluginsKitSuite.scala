package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Method, Response, Status, Url}
import com.histmersion.util.plugins.{CopyLimit, PluginSet}
import com.histmersion.util.storage.{Content, Root}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class FetcherPluginsKitSuite extends FunSuite:
  private val arxiv = Plugin.Info.Id("arxiv")
  private val kit = FetcherKit(getClass.getClassLoader)

  private def site(host: PluginHarness.Host): PluginHarness.Site =
    PluginHarness.Site(
      environment = Map.empty,
      clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC),
      budget = Duration.ofSeconds(5L),
      loader = getClass.getClassLoader,
      host = host,
      largest = CopyLimit(1048576L)
    )

  private val acquire = PluginHarness.Host("histmersion.acquire.arxiv.url = \"https://arxiv.org\"")

  private val pdf = Content.utf8("%PDF-1.5\n" + "x" * 2048)

  private def preprint(id: SourceFetcher.Work.Arxiv): SourceFetcher.Work =
    SourceFetcher.Work(None, Some(id), None, None, None, None, None, Vector.empty, None)

  private val bare = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)

  test("arxiv registers its fetcher from the host's acquire settings, asking nothing while it registers"):
    val seen = PluginHarness.run(arxiv, PluginHarness.Block(""), HttpMode.Stub(Map.empty), site(acquire)) { harness =>
      (harness.status, harness.requests)
    }
    assertEquals(seen, Right((PluginSet.Status.Registered, Vector.empty)))

  test("arxiv: the preprint's PDF by its id; no id is a miss and asks nothing"):
    val url = Url("https://arxiv.org/pdf/2101.00001")
    val stubs = Map(url -> Response(Status(200), Vector.empty, pdf))
    val seen = PluginHarness.run(arxiv, PluginHarness.Block(""), HttpMode.Stub(stubs), site(acquire)) { harness =>
      (
        harness.fetch(Registry.Id("arxiv"), preprint(SourceFetcher.Work.Arxiv("2101.00001"))).map {
          case SourceFetcher.Fetched.Found(file)             => (file.source, file.url, file.extension)
          case missed @ SourceFetcher.Fetched.Miss(_, _)     => fail(missed.toString)
          case refused @ SourceFetcher.Fetched.Refused(_, _) => fail(refused.toString)
          case elsewhere @ (SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
            fail(elsewhere.toString)
        },
        harness.fetch(Registry.Id("arxiv"), bare),
        harness.requests
      )
    }
    assertEquals(
      seen,
      Right(
        (
          Right(
            (
              SourceFetcher.File.Source("arxiv"),
              Some(SourceFetcher.File.Url("https://arxiv.org/pdf/2101.00001")),
              SourceFetcher.File.Extension("pdf")
            )
          ),
          Right(
            SourceFetcher.Fetched.Miss(
              SourceFetcher.Absence.NoIdentifier,
              Plugin.Failure.Invalid(Plugin.Failure.Field("arxiv"))
            )
          ),
          Vector(PluginHarness.Request(Method.Get, url))
        )
      )
    )

  test("arxiv: a preprint the server does not hold is a miss"):
    val seen = PluginHarness.run(arxiv, PluginHarness.Block(""), HttpMode.Stub(Map.empty), site(acquire)) { harness =>
      harness.fetch(Registry.Id("arxiv"), preprint(SourceFetcher.Work.Arxiv("2101.99999")))
    }
    assertEquals(
      seen,
      Right(Right(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)))
    )

  test("arxiv: without the host's arxiv URL it does not register; a key of its own block it does not know fails it"):
    val unset =
      PluginHarness.run(arxiv, PluginHarness.Block(""), HttpMode.Stub(Map.empty), site(PluginHarness.Host.none)) {
        _.status
      }
    assertEquals(
      unset.map(statusCase),
      Right("Failed")
    )
    val unknown =
      PluginHarness.run(
        arxiv,
        PluginHarness.Block("url = \"https://elsewhere.example\""),
        HttpMode.Stub(Map.empty),
        site(acquire)
      ) {
        _.status
      }
    assertEquals(unknown.map(statusCase), Right("Failed"))

  test("arxiv, recorded: a CC BY 4.0 preprint's PDF (arXiv:2401.06701)"):
    assertEquals(
      kit.fetched(
        arxiv,
        acquire,
        Registry.Id("arxiv"),
        preprint(SourceFetcher.Work.Arxiv("2401.06701")),
        Root("src/test/recordings/arxiv-found")
      ),
      Right(
        (
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("arxiv"),
            Some(SourceFetcher.File.Url("https://arxiv.org/pdf/2401.06701")),
            SourceFetcher.File.Extension("pdf"),
            67439
          ),
          Vector(PluginHarness.Request(Method.Get, Url("https://arxiv.org/pdf/2401.06701")))
        )
      )
    )

  test("arxiv, recorded: an id arXiv never gave out is a miss"):
    assertEquals(
      kit.fetched(
        arxiv,
        acquire,
        Registry.Id("arxiv"),
        preprint(SourceFetcher.Work.Arxiv("2401.99999")),
        Root("src/test/recordings/arxiv-missing")
      ),
      Right(
        (
          FetcherKit.Seen.Missed(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)),
          Vector(PluginHarness.Request(Method.Get, Url("https://arxiv.org/pdf/2401.99999")))
        )
      )
    )

  private def statusCase(status: PluginSet.Status): String = status match
    case PluginSet.Status.Registered => "Registered"
    case PluginSet.Status.Disabled   => "Disabled"
    case PluginSet.Status.Failed(_)  => "Failed"
