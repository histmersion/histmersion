package com.histmersion
package plugins.fetchers

import plugin.api.{Http, Plugin, SourceFetcher}

import scala.language.experimental.captureChecking

final class Downloads(http: Http^):
  def pdf(source: SourceFetcher.File.Source, url: Http.Url): SourceFetcher.Fetched =
    http.get(url, Vector.empty) match
      case Right(answer) =>
        SourceFetcher.Fetched.Found(
          SourceFetcher.File(
            source,
            Some(SourceFetcher.File.Url.of(url.plain)),
            SourceFetcher.File.Bytes.of(answer.body.plain),
            SourceFetcher.File.Extension("pdf"),
            None
          )
        )
      case Left(failure) => Downloads.failed(failure)

object Downloads:
  def failed(failure: Plugin.Failure): SourceFetcher.Fetched = failure match
    case Plugin.Failure.NotFound          => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, failure)
    case Plugin.Failure.RateLimited(_, _) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, failure)
    case Plugin.Failure.Unreachable       => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
    case Plugin.Failure.Refused(_)        => SourceFetcher.Fetched.Refused(SourceFetcher.Refusal.BotChallenge, failure)
    case Plugin.Failure.Invalid(_)        => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unconfigured, failure)
    case Plugin.Failure.Broken(_)         => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
    case Plugin.Failure.Unreadable(_)     => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)

  def elsewhere(
      source: SourceFetcher.File.Source,
      copies: Vector[(SourceFetcher.File.Url, Option[SourceFetcher.File.Licence])]
  ): SourceFetcher.Fetched =
    copies.filter((url, _) => document(url)) match
      case Vector() => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
      case found    =>
        SourceFetcher.Fetched.Elsewhere(
          found.map((url, licence) => SourceFetcher.Copy(source, url, SourceFetcher.File.Extension("pdf"), licence))
        )

  private def document(url: SourceFetcher.File.Url): Boolean =
    val path = url.plain.trim.takeWhile(character => character != '?' && character != '#')
    notDocument.findFirstIn(path).isEmpty && path.matches("(?i)https?://.+")

  private def notDocument = "(?i)\\.(?:jpe?g|png|gif|tiff?|webp|svg|bmp|ico|mp3|mp4|m4a|wav|avi|mov)$".r

  def noIdentifier(field: Plugin.Failure.Field): SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NoIdentifier, Plugin.Failure.Invalid(field))
