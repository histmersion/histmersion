package com.histmersion.plugins.fetchers

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher, UpstreamBudget}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.http.Client
import com.histmersion.util.plugins.CopyLimit
import com.histmersion.util.storage.Root
import java.time.{Clock, Duration, Instant, ZoneOffset}
import scala.io.Source

final class FetcherKit(loader: ClassLoader):
  def site(
      host: PluginHarness.Host,
      budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld
  ): PluginHarness.Site =
    PluginHarness.Site(
      environment = Map.empty,
      clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC),
      budget = Duration.ofSeconds(60L),
      loader = loader,
      host = host,
      largest = CopyLimit(209715200L),
      budgets = budgets
    )

  def recorded(recording: Root): Either[Problems, HttpMode] =
    HttpMode.chosen(recording, FetcherKit.client, FetcherKit.environment)

  def fetched(
      plugin: Plugin.Info.Id,
      host: PluginHarness.Host,
      fetcher: Registry.Id,
      work: SourceFetcher.Work,
      recording: Root
  ): Either[Problems, (FetcherKit.Seen, Vector[PluginHarness.Request])] =
    recorded(recording).flatMap(mode =>
      PluginHarness
        .run(plugin, PluginHarness.Block(""), mode, site(host)) { harness =>
          harness.fetch(fetcher, work).map(FetcherKit.seen).map(_ -> harness.requests)
        }
        .flatten
    )

object FetcherKit:
  enum Seen derives CanEqual:
    case Found(
        source: SourceFetcher.File.Source,
        url: Option[SourceFetcher.File.Url],
        extension: SourceFetcher.File.Extension,
        bytes: Int
    )
    case Missed(fetched: SourceFetcher.Fetched)

  def seen(fetched: SourceFetcher.Fetched): Seen = fetched match
    case SourceFetcher.Fetched.Found(file) => Seen.Found(file.source, file.url, file.extension, file.bytes.plain.length)
    case missed @ SourceFetcher.Fetched.Miss(_, _)     => Seen.Missed(missed)
    case refused @ SourceFetcher.Fetched.Refused(_, _) => Seen.Missed(refused)
    case elsewhere @ (SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
      Seen.Missed(elsewhere)

  def work(
      doi: Option[SourceFetcher.Work.Doi] = None,
      arxiv: Option[SourceFetcher.Work.Arxiv] = None,
      pmid: Option[SourceFetcher.Work.Pmid] = None,
      pmcid: Option[SourceFetcher.Work.Pmcid] = None,
      archive: Option[SourceFetcher.Work.Archive] = None
  ): SourceFetcher.Work =
    SourceFetcher.Work(doi, arxiv, pmid, pmcid, archive, None, None, Vector.empty, None)

  private def client: Client =
    Client(
      Client.Agent("histmersion-tests (+https://github.com/histmersion/histmersion)"),
      Client.Seconds(20L),
      Client.Seconds(60L),
      Client.Streaming(Client.ChunkBytes(65536L), Client.HeadBytes(65536L))
    )

  private def environment: Map[String, String] =
    val source = Source.fromResource("histmersion/plugin-http.tsv")
    try
      source
        .getLines()
        .map(_.split("\t", 2).toList)
        .collect { case name :: value :: Nil => name -> value }
        .toMap
    finally source.close()
