package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.ingest.Upload
import plugin.api.{Plugin, Registry, SourceFetcher, UpstreamBudget}
import util.http.{Http, Response, Status}
import util.plugins.{CopyLimit, FetchOrder, PluginSet, ProviderCalled, Staged}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.runtime.Live
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class ChainFetchingSuite extends FunSuite:
  import ChainFetchingSuite.*

  test("the copy the first fetcher finds is the library's, with its source, address, bytes and licence"):
    val asked = AtomicReference(Vector.empty[String])
    val fetching = chain(
      Vector(
        step("archive-org", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NoIdentifier), asked),
        step("zq-shelf", SourceFetcher.Access.Open, SourceFetcher.Fetched.Found(file), asked)
      ),
      FetchOrder.Unauthorised.Withheld
    )
    fetching.fetch(wanted, Fetching.Path.LegalOnly) match
      case Fetching.Fetched.Found(copy) =>
        assertEquals(copy.source, Fetching.Source("zq-shelf"))
        assertEquals(copy.url, Some(Work.Url("https://shelf.zq.example/licensed.pdf")))
        assertEquals(copy.host, Some(Fetching.Host("shelf.zq.example")))
        assertEquals(copy.bytes, Upload.Bytes.copied(pdf.toBytes))
        assertEquals(copy.licence, Some(Work.Licence("CC BY 4.0")))
        assertEquals(copy.upload.name, Upload.Name("paper.pdf"))
      case Fetching.Fetched.Missing(answers) => fail(answers.toString)

  test("no copy names every fetcher's answer in the chain's order; an unauthorised one is withheld on the legal path"):
    val asked = AtomicReference(Vector.empty[String])
    val steps = Vector(
      step("unpaywall", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NotHeld), asked),
      step("zq-unauthorised", SourceFetcher.Access.Unauthorised, missing(SourceFetcher.Absence.NotHeld), asked),
      step(
        "landing",
        SourceFetcher.Access.Open,
        SourceFetcher.Fetched.Refused(
          SourceFetcher.Refusal.BotChallenge,
          Plugin.Failure.Refused(Plugin.Failure.Reason("a challenge page"))
        ),
        asked
      )
    )
    def unauthorised: Int = asked.get().count(_ == "zq-unauthorised")
    val legal = chain(steps, FetchOrder.Unauthorised.Allowed).fetch(wanted, Fetching.Path.LegalOnly)
    assertEquals(
      legal,
      Fetching.Fetched.Missing(
        Vector(
          Fetching.Answer(
            Fetching.Fetcher("unpaywall"),
            Fetching.Said.Missed(Fetching.Absence.NotHeld, Fetching.Failure.NotFound)
          ),
          Fetching.Answer(Fetching.Fetcher("zq-unauthorised"), Fetching.Said.Withheld),
          Fetching.Answer(
            Fetching.Fetcher("landing"),
            Fetching.Said
              .Refused(Fetching.Refusal.BotChallenge, Fetching.Failure.Refused(Fetching.Reason("a challenge page")))
          )
        )
      )
    )
    assertEquals(unauthorised, 0)
    val _ = chain(steps, FetchOrder.Unauthorised.Withheld).fetch(wanted, Fetching.Path.AnyAllowed)
    assertEquals(unauthorised, 0)
    val _ = chain(steps, FetchOrder.Unauthorised.Allowed).fetch(wanted, Fetching.Path.AnyAllowed)
    assertEquals(unauthorised, 1)

  test("the configured order runs first, every other registered fetcher after it"):
    val order = AtomicReference(Vector.empty[String])
    val steps = Vector(
      step("first", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NotHeld), order),
      step("second", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NotHeld), order)
    )
    val fetching = ChainFetching(
      guarded,
      silent,
      HostDownload(offline, CopyLimit(1048576L)),
      UpstreamBudget.Lender.withheld,
      Live.fixed(PluginSet.empty.modify(_.fetchers).setTo(steps)),
      Live.fixed(ChainFetching.Settings(Vector(Registry.Id("second")), FetchOrder.Unauthorised.Withheld))
    )
    val _ = fetching.fetch(wanted, Fetching.Path.LegalOnly)
    assertEquals(order.get(), Vector("second", "first"))

  test("an attempt's generation follows the live fetcher order and legal gate settings"):
    val asked = AtomicReference(Vector.empty[String])
    val steps = Vector(
      step("first", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NotHeld), asked),
      step("second", SourceFetcher.Access.Open, missing(SourceFetcher.Absence.NotHeld), asked)
    )
    val settings =
      AtomicReference(ChainFetching.Settings(Vector(Registry.Id("first")), FetchOrder.Unauthorised.Withheld))
    val live = new Live[ChainFetching.Settings]:
      def current: ChainFetching.Settings = settings.get()
    val fetching = ChainFetching(
      guarded,
      silent,
      HostDownload(offline, CopyLimit(1048576L)),
      UpstreamBudget.Lender.withheld,
      Live.fixed(PluginSet.empty.modify(_.fetchers).setTo(steps)),
      live
    )
    val first = fetching.generation
    settings.set(ChainFetching.Settings(Vector(Registry.Id("second")), FetchOrder.Unauthorised.Withheld))
    val reversed = fetching.generation
    assertNotEquals(first, reversed)
    settings.set(ChainFetching.Settings(Vector(Registry.Id("second")), FetchOrder.Unauthorised.Allowed))
    assertNotEquals(reversed, fetching.generation)
    assertEquals(asked.get(), Vector.empty)

  test("the work the fetchers see carries the wanted identifiers and catalogue data"):
    val work = ChainFetching.work(
      Fetching.Wanted(
        doi = Some(Work.Doi("10.5555/zq.open")),
        arxiv = Some(Work.ArxivId("2101.00001")),
        title = Some(Work.Title("Tin roads of Zqland")),
        authors = Vector(Work.Author("Ann Zqauthor")),
        year = Some(Year(2019L))
      )
    )
    assertEquals(work.doi, Some(SourceFetcher.Work.Doi("10.5555/zq.open")))
    assertEquals(work.arxiv, Some(SourceFetcher.Work.Arxiv("2101.00001")))
    assertEquals(work.year, Some(SourceFetcher.Work.Year(2019)))
    assertEquals(work.authors, Vector(SourceFetcher.Work.Author("Ann Zqauthor")))

  test("a URL's host is read without its scheme, user, port, path or query"):
    assertEquals(
      Fetching.Host.of(Work.Url("https://user@shelf.zq.example:8443/a.pdf?x=1")),
      Some(Fetching.Host("shelf.zq.example"))
    )
    assertEquals(
      Fetching.Host.of(Work.Url("http://127.0.0.1:4711/files/zq-open.pdf")),
      Some(Fetching.Host("127.0.0.1"))
    )
    assertEquals(Fetching.Host.of(Work.Url("https://[::1]:8443/x")), Some(Fetching.Host("[::1]")))
    assertEquals(Fetching.Host.of(Work.Url("no address")), None)

object ChainFetchingSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)

  private def guarded: Guarded = Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none)

  private def offline: Http = Http.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8(""))))

  private def silent: PluginLog.Sink = new PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit = ()

  private def pdf: Content = Content.utf8("%PDF-1.4\n" + "z" * 2048)

  private def file: SourceFetcher.File =
    SourceFetcher.File(
      SourceFetcher.File.Source("zq-shelf"),
      Some(SourceFetcher.File.Url("https://shelf.zq.example/licensed.pdf")),
      SourceFetcher.File.Bytes.of(pdf.toBytes),
      SourceFetcher.File.Extension("pdf"),
      Some(SourceFetcher.File.Licence("CC BY 4.0"))
    )

  private def wanted: Fetching.Wanted =
    Fetching.Wanted(Some(Work.Doi("10.5555/zq.licensed")), None, None, Vector.empty, None)

  private def missing(absence: SourceFetcher.Absence): SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(absence, Plugin.Failure.NotFound)

  private def step(
      id: String,
      granted: SourceFetcher.Access,
      answer: SourceFetcher.Fetched,
      asked: AtomicReference[Vector[String]]
  ): Staged.Contribution[SourceFetcher] =
    Staged.Contribution(Plugin.Info.Id("zq-probe"), Registry.Id.of(id), Probe(id, granted, answer, asked))

  private def chain(
      steps: Vector[Staged.Contribution[SourceFetcher]],
      unauthorised: FetchOrder.Unauthorised
  ): Fetching =
    ChainFetching(
      guarded,
      silent,
      HostDownload(offline, CopyLimit(1048576L)),
      UpstreamBudget.Lender.withheld,
      Live.fixed(PluginSet.empty.modify(_.fetchers).setTo(steps)),
      Live.fixed(ChainFetching.Settings(steps.map(_.id), unauthorised))
    )

  final private class Probe(
      name: String,
      granted: SourceFetcher.Access,
      answer: SourceFetcher.Fetched,
      asked: AtomicReference[Vector[String]]
  ) extends SourceFetcher:
    def access: SourceFetcher.Access = granted

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      val _ = asked.updateAndGet(_ :+ name)
      answer
