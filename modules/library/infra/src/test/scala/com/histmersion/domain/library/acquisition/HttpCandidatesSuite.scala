package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import kernel.Secret
import plugin.api.{Http as PluginHttp, Plugin, UpstreamBudget}
import util.http.{Header, Http, Response, Status}
import util.runtime.Live
import util.storage.Content

import munit.FunSuite

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class HttpCandidatesSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)
  private def settings: Scholarly.Settings = Scholarly.Settings(
    openalex = Scholarly.Address("http://zq.test/openalex"),
    crossref = Scholarly.Address("http://zq.test/crossref"),
    unpaywall = Scholarly.Address("http://zq.test/unpaywall"),
    semantic = Scholarly.Address("http://zq.test/semantic"),
    wikipedia = Scholarly.Address("http://zq.test/wikipedia"),
    retractions = Scholarly.Address("http://zq.test/retractions"),
    contact = None
  )
  private def addresses: Searching.Addresses = Searching.Addresses(
    europepmc = Scholarly.Address("http://zq.test/europepmc"),
    arxiv = Scholarly.Address("http://zq.test/arxiv"),
    core = Scholarly.Address("http://zq.test/core")
  )
  private def key(index: Candidate.Index): Candidate.WatchKey = Candidate.WatchKey(
    Worklist.Goal("zqa-goal"),
    Candidate.WatchKind.Query,
    Candidate.Subject("zq tin"),
    index
  )

  test("arXiv reads authors, entities and DOI fallback, with master's year-based lookback"):
    val atom = """<feed><entry><id>https://arxiv.org/abs/2101.00001v2</id><title>Tin &amp; copper</title>
      |<published>2021-01-02T00:00:00Z</published><author><name>Ann &amp; Bob</name></author>
      |<summary>A &lt;synthetic&gt; abstract.</summary></entry>
      |<entry><id>https://arxiv.org/abs/2001.00001</id><published>2020-01-01T00:00:00Z</published></entry></feed>""".stripMargin
    val searching = HttpCandidates(
      Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8(atom)))),
      settings,
      addresses,
      Live.fixed(None),
      UpstreamBudget.Lender.withheld,
      clock
    )
    val found: Vector[Work] = searching
      .read(key(Candidate.Index("arxiv")), LocalDate.parse("2021-12-01"), Searching.Limit(25))
      .fold(_ => fail("arXiv response"), identity)
    assertEquals(found.size, 1)
    val work = found.headOption.getOrElse(fail("work"))
    assertEquals(work.candidateDoi, Some(Work.Doi("10.48550/arxiv.2101.00001")))
    assertEquals(work.title, Some(Work.Title("Tin & copper")))
    assertEquals(work.authors, Vector(Work.Author("Ann & Bob")))
    assertEquals(work.summary, Some(Work.Abstract("A <synthetic> abstract.")))
    assertEquals(work.year, Some(Year(2021L)))
    assertEquals(work.venue, Some(Work.Venue("arXiv")))

  test("an unconfigured or withheld CORE search sends no request"):
    val calls = AtomicReference(Vector.empty[Candidate.Index])
    val http = Http.scripted(_ =>
      val _ = calls.updateAndGet(_ :+ Candidate.Index("core"))
      Right(Response(Status(200), Vector.empty, Content.utf8("{}")))
    )
    val missing = HttpCandidates(http, settings, addresses, Live.fixed(None), UpstreamBudget.Lender.withheld, clock)
    val withheld = HttpCandidates(
      http,
      settings,
      addresses,
      Live.fixed(Some(Secret(Header.Value("fixture")))),
      UpstreamBudget.Lender.withheld,
      clock
    )
    val watch = key(Candidate.Index("core"))
    val since = LocalDate.parse("2026-01-01")
    assertEquals(
      missing.read(watch, since, Searching.Limit(25)).left.map(_.toVector),
      Left(Vector(Searching.Problem.Unconfigured(Candidate.Index("core"))))
    )
    assertEquals(
      withheld.read(watch, since, Searching.Limit(25)).left.map(_.toVector),
      Left(Vector(Searching.Problem.Unasked(Candidate.Index("core"))))
    )
    assertEquals(calls.get(), Vector.empty)

  test("CORE reserves a search and reports Retry-After to the shared budget"):
    val purposes = AtomicReference(Vector.empty[UpstreamBudget.Purpose])
    val observed = AtomicReference(Vector.empty[Either[Plugin.Failure, PluginHttp.Answer]])
    val budgets = new UpstreamBudget.Lender:
      def budget(upstream: UpstreamBudget.Upstream): UpstreamBudget = new UpstreamBudget:
        def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] =
          val _ = purposes.updateAndGet(_ :+ purpose)
          Right(())
        def observe(answer: Either[Plugin.Failure, PluginHttp.Answer]): Unit =
          val _ = observed.updateAndGet(_ :+ answer)
    val searching = HttpCandidates(
      Http.scripted(_ =>
        Right(Response(Status(429), Vector(Header(Header.Name("Retry-After"), Header.Value("60"))), Content.utf8("{}")))
      ),
      settings,
      addresses,
      Live.fixed(Some(Secret(Header.Value("fixture")))),
      budgets,
      clock
    )
    assert(searching.read(key(Candidate.Index("core")), LocalDate.parse("2026-01-01"), Searching.Limit(25)).isLeft)
    assertEquals(purposes.get(), Vector(UpstreamBudget.Purpose.Search))
    observed.get() match
      case Vector(Left(Plugin.Failure.RateLimited(Some(seconds), headers))) =>
        assertEquals(seconds, Plugin.Failure.Seconds(60L))
        assert(headers.contains(PluginHttp.Header.Name("retry-after")))
      case other => fail(other.toString)
