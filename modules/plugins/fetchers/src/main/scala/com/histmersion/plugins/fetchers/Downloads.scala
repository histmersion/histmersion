package com.histmersion
package plugins.fetchers

import com.histmersion.util.problem.Text.sentence
import com.histmersion.plugin.Header

import com.histmersion.plugin.{Fetch, FetchedFile}
import com.histmersion.plugin.Plugin
import com.histmersion.util.problem.{External, Problem}
import com.histmersion.upstreams.landing.RepositoryLanding
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final class Downloads(http: Plugin.Http):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pdf(
      log: Plugin.Log,
      source: FetchedFile.Source,
      url: Plugin.Http.Url,
      headers: Map[Header.Name, Header.Value] = Map.empty
  ): Fetch =
    http.get(url, headers).map(body => FetchedFile.Bytes(body.value)) match
      case Right(b) if Downloads.looksLikePdf(b) =>
        Fetch.Found(FetchedFile(source, Some(FetchedFile.Url(url.value)), b, FetchedFile.Extension("pdf")))
      case Right(b) =>
        log.info(
          Plugin.Log.Line(s"$source: $url returned ${b.value.length} bytes that are not a PDF — skipping")
        )
        Fetch.Miss(
          Fetch.Absence.NotHeld,
          Problem.Upstream.BadReply.here(
            Problem.Upstream.Name.of(source),
            Problem.Upstream.Url.of(url),
            Problem.Upstream.Shape.Document,
            if RepositoryLanding.looksLikeHtml(RepositoryLanding.PageBytes(b.value)) then
              External.Reported("a web page, not a PDF")
            else External.Reported(s"${b.value.length} bytes that are not a PDF")
          )
        )
      case Left(e) =>
        log.info(Plugin.Log.Line(s"$source fetch failed (${e.sentence})"))
        Fetch.failed(e)

object Downloads:
  export com.histmersion.upstreams.identifiers.Md5

  val NotPdf: Fetch = Fetch.Miss(
    Fetch.Absence.NotHeld,
    Problem.Io.Corrupt(Problem.Io.Format.Pdf, Problem.Where("the download"), Problem.Io.Damage.Undecodable)
  )

  val NoPage: Fetch =
    Fetch.Miss(Fetch.Absence.NotHeld, Problem.NotFound.Entity(Problem.TypeName("Copy"), Problem.Raw("landing page")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def looksLikePdf(b: FetchedFile.Bytes): Boolean =
    b.value.length > 1024 && String(b.value.take(1024), "ISO-8859-1").contains("%PDF")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def md5(b: FetchedFile.Bytes): Option[Md5] =
    scala.util
      .Try(java.security.MessageDigest.getInstance("MD5").digest(b.value).map("%02x".format(_)).mkString)
      .toOption
      .map(h => Md5(h))
