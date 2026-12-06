package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, Registry, Settings, SourceFetcher}

final class ArxivPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id.of("arxiv"), Plugin.Info.Version.of("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      read <- settings.text(ArxivPlugin.urlKey)
      base <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of("acquire.arxiv.url")))
      _ <- context.sourceFetchers.add(Registry.Id.of("arxiv"), ArxivPlugin.Preprints(base, Downloads(context.http)))
    yield ()

object ArxivPlugin:
  private def urlKey: Settings.Key = Settings.Key.of("acquire.arxiv.url")

  final class Preprints(base: Settings.Text, downloads: Downloads^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      work.arxiv match
        case None     => Downloads.noIdentifier(Plugin.Failure.Field.of("arxiv"))
        case Some(id) =>
          downloads.pdf(
            SourceFetcher.File.Source.of("arxiv"),
            Http.Url.of(s"${base.plain.stripSuffix("/")}/pdf/${id.plain}")
          )
