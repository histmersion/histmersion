package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, Registry, SourceFetcher}

final class UnrelatedGrant:
  def read(context: Plugin.Context^, unrelated: Http^): Either[Plugin.Failure, Unit] =
    context.sourceFetchers.add(
      Registry.Id("probe"),
      new SourceFetcher:
        def access: SourceFetcher.Access = SourceFetcher.Access.Open
        def fetch(work: SourceFetcher.Work, call: SourceFetcher.Context^): SourceFetcher.Fetched^{this, call} =
          unrelated.get(Http.Url.of("target"), Vector.empty) match
            case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
            case Right(_)      => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
    )
