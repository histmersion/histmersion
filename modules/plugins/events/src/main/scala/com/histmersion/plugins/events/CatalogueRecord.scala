package com.histmersion
package plugins.events

import plugin.api.{CatalogueEvent, Http, Json, Latitude, Longitude, Plugin, Year}
import upstreams.dating.CatalogDating

import scala.language.experimental.captureChecking

final class CatalogueRecord(val json: Json):
  def field(key: String): Option[Json] = json.asObject.flatMap(_(key))
  def text(key: String): Option[String] = field(key).flatMap(_.asString).map(_.trim).filter(_.nonEmpty)
  def long(key: String): Option[Long] =
    field(key).flatMap(j => j.asLong.orElse(j.asString.flatMap(_.trim.toLongOption)))
  def decimal(key: String): Option[Double] =
    field(key).flatMap(j => j.asDecimal.map(_.toDouble).orElse(j.asString.flatMap(_.trim.toDoubleOption)))
  def array(key: String): Option[Vector[Json]] = field(key).flatMap(_.asArray)
  def binding(key: String): Option[String] = field(key).flatMap(j => CatalogueRecord(j).text("value"))

object CatalogueRecord:
  def garbled: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
  def get(http: Http^, url: Http.Url): Either[Plugin.Failure, Json] =
    http.get(url, Vector.empty).flatMap(answer => Json.parse(answer.body.plain))
  def year(year: CatalogDating.HistoricalYear): Option[Year] =
    Option.when(year.plain.isValidInt)(Year.of(year.plain.toInt))
  def latitude(value: Option[Double]): Option[Latitude] =
    value.filter(v => v.isFinite && v >= -90 && v <= 90).map(Latitude.of)
  def longitude(value: Option[Double]): Option[Longitude] =
    value.filter(v => v.isFinite && v >= -180 && v <= 180).map(Longitude.of)

  def names(fresh: CatalogueEvent, stored: CatalogueEvent): CatalogueEvent =
    CatalogueEvent(
      id = fresh.id,
      url = fresh.url,
      label = fresh.label,
      kind = fresh.kind,
      notBefore = fresh.notBefore,
      notAfter = fresh.notAfter,
      beginBy = fresh.beginBy,
      endFrom = fresh.endFrom,
      lat = fresh.lat,
      lon = fresh.lon,
      historicity = fresh.historicity,
      vei = fresh.vei,
      magnitude = fresh.magnitude,
      deaths = fresh.deaths,
      wikidata = fresh.wikidata,
      names = (stored.names ++ fresh.names).distinct.filterNot(_.plain == fresh.label.plain),
      description = fresh.description,
      group = fresh.group,
      central = fresh.central,
      plusMinus = fresh.plusMinus,
      datingMethod = fresh.datingMethod,
      raw = fresh.raw
    )
