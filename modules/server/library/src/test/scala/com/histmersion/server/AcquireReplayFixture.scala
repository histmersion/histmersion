package com.histmersion
package server

import config.plugins.{FetchChainConfig, PluginHostConfig}
import config.settings.Layers
import domain.kernel.entity.IdSource
import domain.library.acquisition.{ChainFetching, Fetching}
import kernel.boundary.text.Show.shown
import plugin.api.{Plugin, Registry, SourceFetcher, UpstreamBudget}
import util.http.{Http, Response, Status}
import util.plugins.{PluginSet, ProviderCalled, Staged}
import util.plugins.guard.{Guarded, HostDownload}
import util.runtime.Live
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.Assertions.fail

import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class AcquireReplayFixture:
  val unauthorised: AtomicInteger = AtomicInteger(0)
  val requests: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
  val reference: String =
    LibraryOracleServer.bundled +
      """
       |histmersion.acquire {
         |  contact-email = "oracle@example.org"
       |  allow-unauthorised = true
       |  agents-may-use-unauthorised = true
       |}
       |histmersion.plugins.oa-core.api-key = "value:oracle-fixture"
       |""".stripMargin

  def http: Http = Http.scripted { request =>
    val written = request.url.shown
    val _ = requests.updateAndGet(_ :+ written)
    val uri = URI.create(written)
    val raw = Option(uri.getPath)
    val path = (Option(uri.getHost), raw) match
      case (Some("api.openalex.org"), Some(path))  => "/openalex" + path
      case (Some("api.crossref.org"), Some(path))  => "/crossref" + path
      case (Some("api.unpaywall.org"), Some(path)) => "/unpaywall" + path.stripPrefix("/v2")
      case (Some("api.core.ac.uk"), Some(path))    => "/core" + path.stripPrefix("/v3")
      case (Some("www.ebi.ac.uk"), Some(path))     => "/europepmc" + path.stripPrefix("/europepmc/webservices/rest")
      case (Some("arxiv.org"), Some(path))         => "/arxiv" + path
      case (Some("export.arxiv.org"), Some(path))  => "/arxiv-api" + path.stripPrefix("/api")
      case (Some("api.datacite.org"), Some(path))  => "/datacite" + path
      case (Some("repo.zq.example"), Some(path))   => path
      case _                                       => "/unanswered"
    val query = Option(uri.getQuery)
    val (status, body) = path match
      case "/openalex/works/https://doi.org/10.5555/zq.open2" =>
        (
          200,
          Content.utf8(
            """{"id":"https://openalex.org/W2","doi":"https://doi.org/10.5555/zq.open2","display_name":"Bronze of Zqcove","publication_year":2018,"authorships":[{"author":{"display_name":"Lu Zqsecond"}}],"open_access":{"is_oa":true,"oa_status":"green"},"cited_by_count":12,"type":"article"}"""
          )
        )
      case "/openalex/works" if query.exists(_.contains("cites:")) =>
        val (_, _, later) = DiscoveryUpstream.answer("/openalex/works/https://doi.org/10.5555/zq.later", "")
        (200, Content.utf8(s"""{"results":[$later]}"""))
      case "/crossref/works" =>
        (
          200,
          Content.utf8(
            """{"message":{"items":[{"DOI":"10.5555/zq.fresh2","title":["Tin isotopes of Zqland"],"author":[{"given":"Ox","family":"Zqiso"}],"issued":{"date-parts":[[2025]]},"type":"journal-article"},{"DOI":"10.5555/zq.fresh3","title":["Zq slag heaps"],"author":[{"given":"Pi","family":"Zqslag"}],"issued":{"date-parts":[[2025]]},"type":"journal-article","container-title":["Zq Notes"]}]}}"""
          )
        )
      case "/arxiv-api/query"               => (200, Content.utf8("<feed></feed>"))
      case p if p.startsWith("/files/")     => (200, AcquireReplayFixture.pdf(p.stripPrefix("/files/")))
      case p if p.startsWith("/arxiv/pdf/") =>
        (200, AcquireReplayFixture.pdf("arxiv-" + p.stripPrefix("/arxiv/pdf/")))
      case "/unpaywall/10.5555/zq.open" =>
        (
          200,
          Content.utf8(
            """{"is_oa":true,"best_oa_location":{"url_for_pdf":"https://repo.zq.example/files/zq-open.pdf","license":"cc-by"}}"""
          )
        )
      case "/unpaywall/10.5555/zq.open2" =>
        (
          200,
          Content.utf8(
            """{"is_oa":true,"best_oa_location":{"url_for_pdf":"https://repo.zq.example/files/zq-open2.pdf","license":"CC BY-SA 4.0"}}"""
          )
        )
      case p if p.startsWith("/unpaywall/") =>
        (200, Content.utf8("""{"is_oa":false,"best_oa_location":null}"""))
      case p if p.startsWith("/core/")      => (200, Content.utf8("""{"totalHits":0,"results":[]}"""))
      case p if p.startsWith("/europepmc/") => (200, Content.utf8("""{"resultList":{"result":[]}}"""))
      case _                                =>
        val (code, _, text) = DiscoveryUpstream.answer(path = path, query = query)
        (code, Content.utf8(text))
    Right(Response(if status == 200 then Status(200) else Status(404), Vector.empty, body))
  }

  def fetching(budgets: UpstreamBudget.Lender): Fetching =
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)
    val host = PluginHostConfig.settings(layers.resolved).fold(problem => fail(problem.toString), identity)
    val chain = FetchChainConfig.settings(layers.resolved).fold(problem => fail(problem.toString), identity)
    given Http = http
    val loaded = PluginBoot(
      getClass.getClassLoader,
      host,
      Map.empty,
      TestComposition.clock,
      IdSource.counting(TestComposition.clock.instant())
    )
      .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)
    val shelf = Staged
      .Contribution[SourceFetcher](Plugin.Info.Id("zq-shelf"), Registry.Id("zq-shelf"), AcquireReplayFixture.Shelf())
    val forbidden = Staged.Contribution(
      Plugin.Info.Id("zq-unauthorised"),
      Registry.Id("zq-unauthorised"),
      new SourceFetcher:
        def access: SourceFetcher.Access = SourceFetcher.Access.Unauthorised
        def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
          val _ = unauthorised.incrementAndGet()
          SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
    )
    val generation = loaded.modify(_.fetchers).using(_ ++ Vector(shelf, forbidden))
    ChainFetching(
      Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none),
      PluginBoot.Logged,
      HostDownload(http, chain.largest),
      budgets,
      Live.fixed(generation),
      Live.fixed(ChainFetching.Settings(chain.order, chain.unauthorised))
    )

object AcquireReplayFixture:
  def pdf(name: String): Content = Content.utf8("%PDF-1.4\n% zq fixture " + name + "\n" + "z" * 12288 + "\n%%EOF\n")

  final class Shelf extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      if work.doi.contains(SourceFetcher.Work.Doi("10.5555/zq.licensed")) then
        SourceFetcher.Fetched.Found(
          SourceFetcher.File(
            SourceFetcher.File.Source("zq-shelf"),
            Some(SourceFetcher.File.Url("https://shelf.zq.example/licensed.pdf")),
            SourceFetcher.File.Bytes.of(pdf("licensed").toBytes),
            SourceFetcher.File.Extension("pdf"),
            Some(SourceFetcher.File.Licence("CC BY 4.0"))
          )
        )
      else
        SourceFetcher.Fetched.Miss(
          SourceFetcher.Absence.NotHeld,
          Plugin.Failure.Refused(Plugin.Failure.Reason("the zq shelf has only one work"))
        )
