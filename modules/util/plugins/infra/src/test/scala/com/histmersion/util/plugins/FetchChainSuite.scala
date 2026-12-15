package com.histmersion
package util.plugins

import plugin.api.{Log, Plugin, Registry, SourceFetcher}
import util.http.{Http as Outbound, Response, Status, Url}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.plugins.guard.probe.ChainProbe
import util.storage.Content

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class FetchChainSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)
  private val plugin = Plugin.Info.Id("zq-chain")
  private val work = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)

  private def step(id: Registry.Id, fetcher: SourceFetcher): Staged.Contribution[SourceFetcher] =
    Staged.Contribution(plugin, id, fetcher)

  private def run(
      steps: Vector[Staged.Contribution[SourceFetcher]],
      path: FetchOrder.Path,
      unauthorised: FetchOrder.Unauthorised,
      web: Map[Url, Response] = Map.empty
  ): (FetchOutcome, Vector[PluginLog.Level]) =
    val levels = AtomicReference(Vector.empty[PluginLog.Level])
    val sink = new PluginLog.Sink:
      def written(level: PluginLog.Level, text: PluginLog.Text): Unit =
        val _ = levels.updateAndGet(_ :+ level)
    val outbound = Outbound.scripted(request =>
      Right(web.getOrElse(request.url, Response(Status(404), Vector.empty, Content.utf8(""))))
    )
    val chain = FetchChain(
      Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none),
      sink,
      HostDownload(outbound, CopyLimit(1048576L))
    )
    (chain.fetch(FetchOrder(steps, Vector.empty), work, path, unauthorised), levels.get)

  private def foundBy(outcome: FetchOutcome): Option[Registry.Id] = outcome match
    case FetchOutcome.Found(by, _, _) => Some(by)
    case FetchOutcome.Missing(_)      => None

  private def said(outcome: FetchOutcome): Vector[FetchOutcome.Answer] = outcome match
    case FetchOutcome.Found(_, _, before) => before
    case FetchOutcome.Missing(answers)    => answers

  private def missed: FetchOutcome.Said =
    FetchOutcome.Said.Missed(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  private def refused: FetchOutcome.Said =
    FetchOutcome.Said.Refused(
      SourceFetcher.Refusal.BotChallenge,
      Plugin.Failure.Refused(Plugin.Failure.Reason("a challenge page"))
    )

  test("a host copy wins without calling its fallback"):
    val url = SourceFetcher.File.Url("https://repo.zq.example/copy.pdf")
    val copy = SourceFetcher.Copy(SourceFetcher.File.Source("probe"), url, SourceFetcher.File.Extension("pdf"), None)
    val fallback = new SourceFetcher.Fallback:
      def fetch(context: SourceFetcher.Context): SourceFetcher.Fetched = throw AssertionError("must not resume")
    val (outcome, _) = run(
      Vector(step(Registry.Id("open"), ChainProbe.open(SourceFetcher.Fetched.AfterCopies(Vector(copy), fallback)))),
      FetchOrder.Path.LegalOnly,
      FetchOrder.Unauthorised.Withheld,
      Map(
        Url("https://repo.zq.example/copy.pdf") ->
          Response(Status(200), Vector.empty, Content.utf8("%PDF-1.4\n" + "p" * 2048))
      )
    )
    assertEquals(foundBy(outcome), Some(Registry.Id("open")))

  test("every non-copy answer is logged once with its fetcher and reason; a refusal is never retried"):
    val calls = AtomicReference(0)
    val logs = AtomicReference(Vector.empty[PluginLog.Text])
    val sink = new PluginLog.Sink:
      def written(level: PluginLog.Level, text: PluginLog.Text): Unit =
        val _ = logs.updateAndGet(_ :+ text)
    val refusal = new SourceFetcher:
      def access: SourceFetcher.Access = SourceFetcher.Access.Open
      def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
        val _ = calls.updateAndGet(_ + 1)
        ChainProbe.refusing
    val chain = FetchChain(
      Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none),
      sink,
      HostDownload(
        Outbound.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8("")))),
        CopyLimit(1048576L)
      )
    )
    val outcome = chain.fetch(
      FetchOrder(
        Vector(
          step(Registry.Id("miss"), ChainProbe.open(ChainProbe.missing)),
          step(Registry.Id("refuse"), refusal),
          step(Registry.Id("found"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.pdf)))
        ),
        Vector.empty
      ),
      work,
      FetchOrder.Path.LegalOnly,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(foundBy(outcome), Some(Registry.Id("found")))
    assertEquals(calls.get(), 1)
    assertEquals(
      logs.get(),
      Vector(
        Log.Line("zq-chain: acquire: miss: no copy — the upstream holds no copy"),
        Log.Line("zq-chain: acquire: refuse: no copy — a challenge page")
      ).map(PluginLog.Text.lift.carried(_))
    )

  test("a fallback runs through the guard; a thrown failure does not stop the next fetcher"):
    val fallback = new SourceFetcher.Fallback:
      def fetch(context: SourceFetcher.Context): SourceFetcher.Fetched = throw IllegalStateException("probe")
    val (outcome, _) = run(
      Vector(
        step(Registry.Id("broken"), ChainProbe.open(SourceFetcher.Fetched.AfterCopies(Vector.empty, fallback))),
        step(Registry.Id("next"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.pdf)))
      ),
      FetchOrder.Path.LegalOnly,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(foundBy(outcome), Some(Registry.Id("next")))
    assert(said(outcome).exists(_.said match
      case FetchOutcome.Said.Failed(_)                                                                      => true
      case FetchOutcome.Said.Missed(_, _) | FetchOutcome.Said.Refused(_, _) | FetchOutcome.Said.Withheld(_) => false))

  test("a fallback cannot recursively schedule another fallback"):
    val calls = AtomicReference(0)
    val fallback = new SourceFetcher.Fallback:
      def fetch(context: SourceFetcher.Context): SourceFetcher.Fetched =
        val _ = calls.updateAndGet(_ + 1)
        SourceFetcher.Fetched.AfterCopies(Vector.empty, this)
    val (outcome, _) = run(
      Vector(step(Registry.Id("open"), ChainProbe.open(SourceFetcher.Fetched.AfterCopies(Vector.empty, fallback)))),
      FetchOrder.Path.LegalOnly,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(calls.get(), 1)
    assertEquals(
      said(outcome).map(_.said),
      Vector(
        FetchOutcome.Said
          .Missed(SourceFetcher.Absence.Unanswered, Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal))
      )
    )

  test("the first fetcher that finds a copy answers, with what the ones before it said; the rest are not asked"):
    val (outcome, _) = run(
      Vector(
        step(Registry.Id("miss"), ChainProbe.open(ChainProbe.missing)),
        step(Registry.Id("refuse"), ChainProbe.open(ChainProbe.refusing)),
        step(Registry.Id("find"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.pdf))),
        step(Registry.Id("later"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.pdf)))
      ),
      FetchOrder.Path.AnyAllowed,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(foundBy(outcome), Some(Registry.Id("find")))
    assertEquals(
      said(outcome),
      Vector(FetchOutcome.Answer(Registry.Id("miss"), missed), FetchOutcome.Answer(Registry.Id("refuse"), refused))
    )

  test("a copy named a PDF that is none is no copy: the chain goes on"):
    val (outcome, levels) = run(
      Vector(
        step(Registry.Id("fake"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.notPdf))),
        step(Registry.Id("real"), ChainProbe.open(SourceFetcher.Fetched.Found(ChainProbe.pdf)))
      ),
      FetchOrder.Path.LegalOnly,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(foundBy(outcome), Some(Registry.Id("real")))
    assertEquals(
      said(outcome).map(_.said),
      Vector(
        FetchOutcome.Said.Missed(SourceFetcher.Absence.NotHeld, Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      )
    )
    assertEquals(levels, Vector(PluginLog.Level.Info, PluginLog.Level.Info))

  test("an unauthorised fetcher is withheld on the legal path, and unless allowed; asked, with a warning, otherwise"):
    val unauthorised =
      Vector(step(Registry.Id("shadow"), ChainProbe.unauthorised(SourceFetcher.Fetched.Found(ChainProbe.pdf))))
    List(
      (FetchOrder.Path.LegalOnly, FetchOrder.Unauthorised.Allowed),
      (FetchOrder.Path.LegalOnly, FetchOrder.Unauthorised.Withheld),
      (FetchOrder.Path.AnyAllowed, FetchOrder.Unauthorised.Withheld)
    ).foreach { (path, allowance) =>
      val (outcome, levels) = run(unauthorised, path, allowance)
      assertEquals(
        said(outcome),
        Vector(
          FetchOutcome.Answer(Registry.Id("shadow"), FetchOutcome.Said.Withheld(SourceFetcher.Access.Unauthorised))
        ),
        (path, allowance).toString
      )
      assertEquals(levels, Vector(PluginLog.Level.Info))
    }
    val (asked, levels) = run(unauthorised, FetchOrder.Path.AnyAllowed, FetchOrder.Unauthorised.Allowed)
    assertEquals(foundBy(asked), Some(Registry.Id("shadow")))
    assertEquals(levels, Vector(PluginLog.Level.Warn))

  test("no fetcher finds a copy: every answer, in the chain's order"):
    val (outcome, _) = run(
      Vector(
        step(Registry.Id("a"), ChainProbe.open(ChainProbe.missing)),
        step(Registry.Id("b"), ChainProbe.open(ChainProbe.refusing))
      ),
      FetchOrder.Path.AnyAllowed,
      FetchOrder.Unauthorised.Allowed
    )
    assertEquals(foundBy(outcome), None)
    assertEquals(
      said(outcome),
      Vector(FetchOutcome.Answer(Registry.Id("a"), missed), FetchOutcome.Answer(Registry.Id("b"), refused))
    )

  test("a fetcher that names its copies elsewhere: the host downloads them, plain http never, the first copy wins"):
    def copy(url: String): SourceFetcher.Copy = ChainProbe.copy(url)
    val pdf = ChainProbe.pdfContent
    val (outcome, _) = run(
      Vector(
        step(
          Registry.Id("open"),
          ChainProbe.open(
            SourceFetcher.Fetched.Elsewhere(
              Vector(copy("http://repo.zq.example/a.pdf"), copy("https://repo.zq.example/b.pdf"))
            )
          )
        )
      ),
      FetchOrder.Path.AnyAllowed,
      FetchOrder.Unauthorised.Withheld,
      Map(
        Url("http://repo.zq.example/a.pdf") -> Response(Status(200), Vector.empty, pdf),
        Url("https://repo.zq.example/b.pdf") -> Response(Status(200), Vector.empty, pdf)
      )
    )
    outcome match
      case FetchOutcome.Found(by, file, _) =>
        assertEquals(by, Registry.Id("open"))
        assertEquals(file.url, Some(SourceFetcher.File.Url("https://repo.zq.example/b.pdf")))
      case FetchOutcome.Missing(answers) => fail(answers.toString)

  test("a fetcher that names no copies elsewhere has missed"):
    val (outcome, _) = run(
      Vector(step(Registry.Id("open"), ChainProbe.open(SourceFetcher.Fetched.Elsewhere(Vector.empty)))),
      FetchOrder.Path.AnyAllowed,
      FetchOrder.Unauthorised.Withheld
    )
    assertEquals(said(outcome), Vector(FetchOutcome.Answer(Registry.Id("open"), missed)))
