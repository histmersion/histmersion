package com.histmersion.upstreams.core

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Credential, Http, Plugin, SourceFetcher, UpstreamBudget}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

final class CoreApi(base: CoreApi.Base, credential: Credential, http: Http):
  def lookup(doi: SourceFetcher.Work.Doi, budget: UpstreamBudget): Either[Plugin.Failure, CoreApi.Locations] =
    val query = CoreApi.encoded(s"doi:\"${doi.plain}\"")
    metered(Http.Url.of(s"${base.root}/search/works/?q=$query&limit=1"), UpstreamBudget.Purpose.Lookup, budget)
      .flatMap(answer => CoreApi.read(answer.body))

  def output(id: CoreApi.Output, budget: UpstreamBudget): Either[Plugin.Failure, SourceFetcher.File] =
    val url = Http.Url.of(s"${base.root}/outputs/${CoreApi.encoded(id.plain)}/download")
    metered(url, UpstreamBudget.Purpose.Download, budget).flatMap(answer =>
      if CoreApi.pdf(answer.body) then
        Right(
          SourceFetcher.File(
            SourceFetcher.File.Source("core"),
            Some(SourceFetcher.File.Url.of(url.plain)),
            SourceFetcher.File.Bytes.of(answer.body.plain),
            SourceFetcher.File.Extension("pdf"),
            None
          )
        )
      else Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    )

  private def metered(
      url: Http.Url,
      purpose: UpstreamBudget.Purpose,
      budget: UpstreamBudget
  ): Either[Plugin.Failure, Http.Answer] =
    budget.take(purpose).flatMap { _ =>
      val answer =
        http.get(url, Vector(Http.Header(Http.Header.Name("Authorization"), Http.Header.Value.Bearer(credential))))
      budget.observe(answer)
      answer
    }

object CoreApi:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[CoreApi] def root: String = base.plain.stripSuffix("/")

  type Output = Output.T
  object Output extends Plugin.Value[String]

  final case class Locations(urls: Vector[SourceFetcher.File.Url], outputs: Vector[Output])

  private def encoded(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)

  def read(body: Http.Answer.Body): Either[Plugin.Failure, Locations] =
    val document =
      try Some(readFromArray[Json](body.plain.iterator.toArray))
      catch case _: JsonReaderException => None
    document
      .flatMap(_.asObject)
      .flatMap(_("results"))
      .flatMap(_.asArray)
      .toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      .map { results =>
        val urls = results.toVector
          .flatMap(_.asObject)
          .flatMap(_("downloadUrl"))
          .flatMap(_.asString)
          .map(_.trim)
          .filter(_.nonEmpty)
        val outputs =
          urls.flatMap(url => coreDownload.findFirstMatchIn(url).flatMap(found => Option(found.group(1)))) ++
            results.toVector
              .flatMap(_.asObject)
              .flatMap(_("outputs"))
              .flatMap(_.asArray)
              .flatMap(_.toVector)
              .flatMap(_.asString)
              .flatMap(url => coreOutput.findFirstMatchIn(url.trim).flatMap(found => Option(found.group(1))))
        Locations(urls.map(SourceFetcher.File.Url.of).distinct, outputs.distinct.map(Output.of))
      }

  private def coreDownload = "(?i)^https?://(?:www\\.)?core\\.ac\\.uk/download/(?:pdf/)?(\\d+)\\.pdf(?:$|[?#])".r
  private def coreOutput = "(?i)/v3/outputs/(\\d+)/?$".r

  private def pdf(body: Http.Answer.Body): Boolean =
    body.plain.length > 1024 && String(body.plain.iterator.take(1024).toArray, StandardCharsets.ISO_8859_1)
      .contains("%PDF")
