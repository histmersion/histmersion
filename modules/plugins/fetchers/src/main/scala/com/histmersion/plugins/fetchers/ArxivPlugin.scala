package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.{Http, Plugin, Registry, Settings, SourceFetcher}

final class ArxivPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("arxiv"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      read <- settings.text(ArxivPlugin.urlKey)
      base <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.arxiv.url")))
      _ <- context.sourceFetchers.add(Registry.Id("arxiv"), ArxivPlugin.Preprints(base, Downloads(context.http)))
    yield ()

object ArxivPlugin:
  private def urlKey: Settings.Key = Settings.Key("acquire.arxiv.url")

  final class Preprints(base: Settings.Text, downloads: Downloads^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      work.arxiv match
        case None     => Downloads.noIdentifier(Plugin.Failure.Field("arxiv"))
        case Some(id) =>
          downloads.pdf(
            SourceFetcher.File.Source("arxiv"),
            Http.Url.of(s"${base.plain.stripSuffix("/")}/pdf/${id.plain}")
          )
