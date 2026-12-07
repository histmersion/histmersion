package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, Registry, Settings, SourceFetcher}

final class RetainedGrant extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("probe"), Plugin.Info.Version("1"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    context.sourceFetchers.add(Registry.Id("probe"), new RetainedGrant.Fetcher(context.http))

object RetainedGrant:
  final class Fetcher(http: Http^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      http.get(Http.Url.of("target"), Vector.empty) match
        case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
        case Right(_)      => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
