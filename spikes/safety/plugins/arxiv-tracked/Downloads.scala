package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}

final class Downloads(http: Http):
  def pdf(source: SourceFetcher.File.Source, url: Http.Url): SourceFetcher.Fetched =
    http.get(url, Vector.empty) match
      case Right(answer) =>
        SourceFetcher.Fetched.Found(
          SourceFetcher.File(
            source,
            Some(SourceFetcher.File.Url.of(url.plain)),
            SourceFetcher.File.Bytes.of(answer.body.plain),
            SourceFetcher.File.Extension.of("pdf"),
            None
          )
        )
      case Left(failure) => Downloads.failed(failure)

object Downloads:
  def failed(failure: Plugin.Failure): SourceFetcher.Fetched = failure match
    case Plugin.Failure.NotFound       => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, failure)
    case Plugin.Failure.RateLimited(_) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, failure)
    case Plugin.Failure.Unreachable    => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
    case Plugin.Failure.Refused(_)     => SourceFetcher.Fetched.Refused(SourceFetcher.Refusal.BotChallenge, failure)
    case Plugin.Failure.Invalid(_)     => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unconfigured, failure)
    case Plugin.Failure.Broken(_)      => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)

  def noIdentifier(field: Plugin.Failure.Field): SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NoIdentifier, Plugin.Failure.Invalid(field))
