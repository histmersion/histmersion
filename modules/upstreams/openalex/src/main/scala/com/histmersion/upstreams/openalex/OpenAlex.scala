package com.histmersion.upstreams.openalex

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

final class OpenAlex(base: OpenAlex.Base, contact: Option[OpenAlex.Contact], http: Http):
  def locations(
      doi: SourceFetcher.Work.Doi,
      memo: SourceFetcher.Memo
  ): Either[Plugin.Failure, Vector[OpenAlex.Location]] =
    record(doi, memo).flatMap(answer => OpenAlex.read(answer.body))

  def record(doi: SourceFetcher.Work.Doi, memo: SourceFetcher.Memo): Either[Plugin.Failure, Http.Answer] =
    val polite = contact.fold("")(address => s"&mailto=${OpenAlex.encoded(address.plain)}")
    val url = Http.Url.of(
      s"${base.root}/works/doi:${OpenAlex.path(doi.plain)}?select=open_access,best_oa_location,locations$polite"
    )
    memo(url)(http.get(url, Vector.empty))

object OpenAlex:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[OpenAlex] def root: String = base.plain.stripSuffix("/")

  type Contact = Contact.T
  object Contact extends Plugin.Value[String]

  final case class Location(pdf: Location.Pdf, licence: Option[Location.Licence])

  object Location:
    type Pdf = Pdf.T
    object Pdf extends Plugin.Value[String]

    type Licence = Licence.T
    object Licence extends Plugin.Value[String]

  def read(body: Http.Answer.Body): Either[Plugin.Failure, Vector[Location]] =
    parsed(body).flatMap(_.asObject).toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)).map { document =>
      val best = document("best_oa_location").flatMap(location).toVector
      val open = document("open_access")
        .flatMap(_.asObject)
        .flatMap(_("oa_url"))
        .flatMap(_.asString)
        .map(url => Location(Location.Pdf.of(url), None))
        .toVector
      val listed = document("locations").flatMap(_.asArray).getOrElse(Vector.empty).flatMap(location)
      (best ++ open ++ listed).distinctBy(_.pdf)
    }

  private def location(entry: Json): Option[Location] =
    entry.asObject.flatMap { fields =>
      fields("pdf_url")
        .flatMap(_.asString)
        .map(url => Location(Location.Pdf.of(url), fields("license").flatMap(_.asString).map(Location.Licence.of)))
    }

  private def parsed(body: Http.Answer.Body): Option[Json] =
    try Some(readFromArray[Json](IArray.genericWrapArray(body.plain).toArray))
    catch case _: JsonReaderException => None

  private def encoded(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)

  private def path(doi: String): String = encoded(doi.trim).replace("%2F", "/").replace("+", "%20")
