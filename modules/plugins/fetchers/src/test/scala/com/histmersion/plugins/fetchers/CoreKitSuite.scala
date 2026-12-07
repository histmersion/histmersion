package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, Registry, SourceFetcher, UpstreamBudget}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.{Header, Response, Status, Url}
import com.histmersion.util.plugins.PluginSet
import com.histmersion.util.storage.{Content, Root}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class CoreKitSuite extends FunSuite:
  private val kit = FetcherKit(getClass.getClassLoader)
  private val plugin = Plugin.Info.Id("oa-core")
  private val fetcher = Registry.Id("core")
  private val work = FetcherKit.work(doi = Some(SourceFetcher.Work.Doi("10.1371/journal.pone.0227504")))
  private val host = PluginHarness.Host("""histmersion.acquire.core {
    url = "https://api.core.ac.uk/v3"
    api-key = ""
    api-downloads = 2
  }""")
  private val configured = PluginHarness.Block("api-key = \"value:non-secret-test-placeholder\"")
  private val lookup = Url(
    "https://api.core.ac.uk/v3/search/works/?q=doi%3A%2210.1371%2Fjournal.pone.0227504%22&limit=1"
  )
  private val copy = Url("https://repo.zq.example/copy.pdf")
  private val first = Url("https://api.core.ac.uk/v3/outputs/1/download")
  private val second = Url("https://api.core.ac.uk/v3/outputs/2/download")
  private val pdf = "%PDF-1.4\n" + "p" * 2048
  private def ok(text: String): Response = Response(Status(200), Vector.empty, Content.utf8(text))
  private val locations = ok("""{"results":[{"downloadUrl":"https://repo.zq.example/copy.pdf",
    "outputs":["https://api.core.ac.uk/v3/outputs/1","https://api.core.ac.uk/v3/outputs/2"]}]}""")

  final private class Budget(allowed: Int) extends UpstreamBudget.Lender:
    private[CoreKitSuite] val taken: AtomicReference[Vector[UpstreamBudget.Purpose]] = AtomicReference(Vector.empty)
    private[CoreKitSuite] val seen: AtomicReference[Vector[Either[Plugin.Failure, Http.Answer]]] = AtomicReference(
      Vector.empty
    )
    private val lent: UpstreamBudget = new UpstreamBudget:
      def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] =
        if taken.get().size >= allowed then Left(Plugin.Failure.RateLimited(None))
        else
          val _ = taken.updateAndGet(_ :+ purpose)
          Right(())
      def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit =
        val _ = seen.updateAndGet(_ :+ answer)
    def budget(upstream: UpstreamBudget.Upstream): UpstreamBudget = lent

  private def run(
      answers: Map[Url, Response],
      budgets: UpstreamBudget.Lender,
      block: PluginHarness.Block = configured,
      source: SourceFetcher.Work = work,
      settings: PluginHarness.Host = host
  ) =
    PluginHarness.run(plugin, block, HttpMode.Stub(answers), kit.site(settings, budgets)) { harness =>
      (harness.status, harness.fetch(fetcher, source).map(FetcherKit.seen), harness.requests.map(_.url))
    }

  test("ordinary copies win before any metered output download"):
    val budget = Budget(3)
    val seen = run(Map(lookup -> locations, copy -> ok(pdf), first -> ok(pdf)), budget)
    assertEquals(seen.map(_._3), Right(Vector(lookup, copy)))
    assertEquals(budget.taken.get(), Vector(UpstreamBudget.Purpose.Lookup))
    assertEquals(budget.seen.get().size, 1)
    assertEquals(seen.map(_._1), Right(PluginSet.Status.Registered))

  test("failed host copies resume the guarded plugin for bounded metered API downloads"):
    val budget = Budget(3)
    val seen = run(Map(lookup -> locations, first -> ok("<html>not a PDF</html>"), second -> ok(pdf)), budget)
    assertEquals(seen.map(_._3), Right(Vector(lookup, copy, first, second)))
    assertEquals(
      budget.taken.get(),
      Vector(UpstreamBudget.Purpose.Lookup, UpstreamBudget.Purpose.Download, UpstreamBudget.Purpose.Download)
    )
    assertEquals(budget.seen.get().size, 3)
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Found(
            SourceFetcher.File.Source("core"),
            Some(SourceFetcher.File.Url("https://api.core.ac.uk/v3/outputs/2/download")),
            SourceFetcher.File.Extension("pdf"),
            pdf.length
          )
        )
      )
    )

  test("a refused lookup reservation sends nothing"):
    val seen = run(Map(lookup -> locations), Budget(0))
    assertEquals(seen.map(_._3), Right(Vector.empty))
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(
            SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, Plugin.Failure.RateLimited(None))
          )
        )
      )
    )

  test("a host that withholds the budget never sends the lookup"):
    val seen = run(Map(lookup -> locations), UpstreamBudget.Lender.withheld)
    assertEquals(seen.map(_._3), Right(Vector.empty))
    assertEquals(
      seen.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(
            SourceFetcher.Fetched
              .Miss(SourceFetcher.Absence.Unanswered, Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
          )
        )
      )
    )

  test("a refused download reservation sends no output request"):
    val seen = run(Map(lookup -> locations, first -> ok(pdf)), Budget(1))
    assertEquals(seen.map(_._3), Right(Vector(lookup, copy)))

  test("without a key or DOI the fetcher registers and sends nothing"):
    val noKey = run(Map.empty, Budget(3), PluginHarness.Block(""))
    assertEquals(noKey.map(_._1), Right(PluginSet.Status.Registered))
    assertEquals(
      noKey.map(_._2),
      Right(
        Right(
          FetcherKit.Seen.Missed(
            SourceFetcher.Fetched
              .Miss(SourceFetcher.Absence.Unconfigured, Plugin.Failure.Invalid(Plugin.Failure.Field("api-key")))
          )
        )
      )
    )
    assertEquals(noKey.map(_._3), Right(Vector.empty))
    assertEquals(run(Map.empty, Budget(3), source = FetcherKit.work()).map(_._3), Right(Vector.empty))

  test("the host's legacy key remains hidden, and the API attempt count comes from the host setting"):
    val limited = PluginHarness.Host("""histmersion.acquire.core {
      url = "https://api.core.ac.uk/v3"
      api-key = "non-secret-test-placeholder"
      api-downloads = 1
    }""")
    val seen = run(Map(lookup -> locations, second -> ok(pdf)), Budget(3), PluginHarness.Block(""), settings = limited)
    assertEquals(seen.map(_._1), Right(PluginSet.Status.Registered))
    assertEquals(seen.map(_._3), Right(Vector(lookup, copy, first)))

  test("a throttled lookup is observed with raw retry and rate headers and sends no downloads"):
    val budget = Budget(3)
    val throttle = Response(
      Status(429),
      Vector(
        Header(Header.Name("Retry-After"), Header.Value("120")),
        Header(Header.Name("X-RateLimit-Remaining"), Header.Value("0"))
      ),
      Content.utf8("")
    )
    val seen = run(Map(lookup -> throttle), budget)
    assertEquals(seen.map(_._3), Right(Vector(lookup)))
    assertEquals(
      budget.seen.get(),
      Vector(
        Left(
          Plugin.Failure.RateLimited(
            Some(Plugin.Failure.Seconds(120L)),
            Map(
              Http.Header.Name("retry-after") -> Http.Header.Value.Text("120"),
              Http.Header.Name("x-ratelimit-remaining") -> Http.Header.Value.Text("0")
            )
          )
        )
      )
    )

  test("a keyless response replays offline through the registered plugin and its host budget"):
    val budget = Budget(1)
    val settings = PluginHarness.Host("""histmersion.acquire.core {
      url = "https://api.core.ac.uk/v3"
      api-downloads = 0
    }""")
    val seen = PluginHarness.run(
      plugin,
      configured,
      HttpMode.Replay(Root("src/test/recordings/core-lookup")),
      kit.site(settings, budget)
    )(harness => (harness.fetch(fetcher, work).map(FetcherKit.seen), harness.requests.map(_.url)))
    assertEquals(seen.map(_._2), Right(Vector(lookup)))
    assertEquals(budget.taken.get(), Vector(UpstreamBudget.Purpose.Lookup))
    assertEquals(budget.seen.get().size, 1)
