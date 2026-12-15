package com.histmersion
package plugins.media

import plugin.api.{
  GazetteerRef,
  Http,
  Json,
  Licence,
  LicenceReader,
  MediaItem,
  MediaRights,
  Period,
  Plugin,
  Settings,
  Year
}
import upstreams.dating.CatalogDating

import scala.language.experimental.captureChecking
import scala.math.round

final class MediaRecord(json: Json):
  def field(name: String): Option[Json] = json.asObject.flatMap(_(name))
  def at(name: String): MediaRecord = MediaRecord(field(name).getOrElse(Json.nullValue))
  def text(name: String): Option[String] =
    field(name).flatMap(j => j.asString.orElse(j.asLong.map(_.toString))).map(_.trim).filter(_.nonEmpty)
  def long(name: String): Option[Long] = field(name).flatMap(_.asLong)
  def number(name: String): Option[Long] = field(name).flatMap(_.asDecimal).map(n => round(n.toDouble))
  def flag(name: String): Option[Boolean] = field(name).flatMap(_.asBoolean)
  def array(name: String): Option[Vector[Json]] = field(name).flatMap(_.asArray)
  def rows(name: String): Vector[MediaRecord] = array(name).getOrElse(Vector.empty).map(MediaRecord(_))
  def texts(name: String): Vector[String] = field(name).toVector
    .flatMap { value =>
      value.asString.toVector ++ value.asArray.toVector.flatten.flatMap(_.asString)
    }
    .map(_.trim)
    .filter(_.nonEmpty)
  def languages(name: String): Vector[String] =
    def values(value: Json): Vector[String] =
      value.asString.toVector ++ value.asArray.toVector.flatten.flatMap(values) ++ value.asObject.toVector.flatMap(
        _.fields
          .sortBy((key, _) => if key == "en" then 0 else if key == "def" then 1 else 2)
          .flatMap((_, v) => values(v))
      )
    field(name).toVector.flatMap(values).map(_.trim).filter(_.nonEmpty).distinct

object MediaRecord:
  def get(http: Http^, url: Http.Url, headers: Vector[Http.Header] = Vector.empty): Either[Plugin.Failure, Json] =
    http.get(url, headers).flatMap(answer => Json.parse(answer.body.plain)).flatMap { json =>
      val record = MediaRecord(json)
      record.field("error") match
        case Some(error) if MediaRecord(error).text("code").contains("maxlag") =>
          Left(Plugin.Failure.RateLimited(None))
        case Some(_) => Left(garbled)
        case None    => Right(json)
    }

  def garbled: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
  def refused(reason: String): Plugin.Failure = Plugin.Failure.Refused(Plugin.Failure.Reason.of(reason))
  def notOpen(field: String, stated: Option[String]): Plugin.Failure =
    refused(s"not Open Access ($field is ${stated.getOrElse("missing")})")
  def missing(field: String): Plugin.Failure = Plugin.Failure.Invalid(Plugin.Failure.Field.of(field))

  def period(first: Option[Long], last: Option[Long]): Option[Period] =
    for
      a <- first.orElse(last)
      b <- last.orElse(first)
      if a != 0 && b != 0 && a.isValidInt && b.isValidInt
      p <- Period.from(start = Year.of(a.min(b).toInt), end = Year.of(a.max(b).toInt)).toOption
    yield p

  def astronomical(year: Long): Long =
    CatalogDating.fromAstronomical(CatalogDating.AstronomicalYear.of(year)).plain

  def geography(fields: Vector[(String, String)]): Vector[(MediaItem.Geography.Field, MediaItem.Geography.Value)] =
    fields.map((key, value) => MediaItem.Geography.Field.of(key) -> MediaItem.Geography.Value.of(value))

  def cc0(author: Option[String], credit: String, url: Settings.Text): MediaRights = MediaRights(
    Licence("CC0-1.0"),
    Some(MediaRights.Url.of(url.plain)),
    author.map(MediaRights.Author.of),
    MediaRights.Credit.of(credit)
  )

  def stated(
      url: Option[String],
      author: Option[String],
      credit: String,
      licences: LicenceReader
  ): Either[Plugin.Failure, MediaRights] =
    url.toRight(refused("no licence stated")).flatMap { value =>
      val read = licences.readUrl(Licence.of(value))
      read.id
        .filter(_ => read.family.plain != "unknown")
        .toRight(refused(s"unknown licence '$value'"))
        .map(_ =>
          MediaRights(
            Licence.of(value),
            Some(MediaRights.Url.of(value)),
            author.map(MediaRights.Author.of),
            MediaRights.Credit.of(credit)
          )
        )
    }

  def gazetteer(uri: String): Option[(GazetteerRef.Scheme, GazetteerRef.Id)] =
    val pleiades = "https?://pleiades\\.stoa\\.org/places/([0-9]+)(?:[/#?].*)?".r
    val geonames = "https?://(?:www\\.|sws\\.)?geonames\\.org/([0-9]+)(?:[/#?].*)?".r
    val wikidata = "https?://(?:www\\.)?wikidata\\.org/(?:wiki|entity)/(Q[1-9][0-9]*)(?:[/#?].*)?".r
    val parsed = uri.trim match
      case pleiades(id) => Some("pleiades" -> id)
      case geonames(id) => Some("geonames" -> id)
      case wikidata(id) => Some("wikidata" -> id)
      case _            => None
    parsed.flatMap((scheme, id) => Option(id).map(value => GazetteerRef.Scheme.of(scheme) -> GazetteerRef.Id.of(value)))
