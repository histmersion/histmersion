package com.histmersion.upstreams.unpaywall

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

final class Unpaywall(base: Unpaywall.Base, contact: Unpaywall.Contact, http: Http):
  def locations(
      doi: SourceFetcher.Work.Doi,
      memo: SourceFetcher.Memo
  ): Either[Plugin.Failure, Vector[Unpaywall.Location]] =
    record(doi, memo).flatMap(answer => Unpaywall.read(answer.body))

  def record(doi: SourceFetcher.Work.Doi, memo: SourceFetcher.Memo): Either[Plugin.Failure, Http.Answer] =
    val url = Http.Url.of(s"${base.root}/${Unpaywall.path(doi.plain)}?email=${Unpaywall.encoded(contact.plain)}")
    memo(url)(http.get(url, Vector.empty))

object Unpaywall:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[Unpaywall] def root: String = base.plain.stripSuffix("/")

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
      val listed = document("oa_locations").flatMap(_.asArray).getOrElse(Vector.empty).flatMap(location)
      (best ++ listed).distinctBy(_.pdf)
    }

  private def location(entry: Json): Option[Location] =
    entry.asObject.flatMap { fields =>
      fields("url_for_pdf")
        .flatMap(_.asString)
        .map(url => Location(Location.Pdf.of(url), fields("license").flatMap(_.asString).map(Location.Licence.of)))
    }

  private def parsed(body: Http.Answer.Body): Option[Json] =
    try Some(readFromArray[Json](IArray.genericWrapArray(body.plain).toArray))
    catch case _: JsonReaderException => None

  private def encoded(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)

  private def path(doi: String): String = encoded(doi.trim).replace("%2F", "/").replace("+", "%20")
