package com.histmersion
package domain.catalogue.stored

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

final case class CatalogueRecordJson(
    provider: String,
    providerId: String,
    url: String,
    label: String,
    kind: String,
    timeSpan: CorrectionJson.TimeSpanJson,
    lat: Option[Double],
    lon: Option[Double],
    historicity: String,
    vei: Option[Int],
    magnitude: Option[Double],
    deaths: Option[Long],
    wikidata: Option[String],
    names: Vector[String],
    description: Option[String],
    group: Option[String],
    central: Option[Long],
    plusMinus: Option[Long],
    datingMethod: Option[String],
    raw: Option[String]
) derives KindlingsJsonValueCodec:
  def record: Event.CatalogueRecord =
    Event.CatalogueRecord(
      provider = Event.Catalogue.lifted(provider),
      providerId = Event.CatalogueRecord.ProviderId.lifted(providerId),
      url = if url.isEmpty then None else Some(Event.CatalogueRecord.Url.lifted(url)),
      label = Event.Label.lifted(label),
      kind = Event.Kind.lifted(kind),
      timeSpan = Event.TimeSpan(
        notBefore = timeSpan.notBefore,
        beginBy = timeSpan.beginBy,
        endFrom = timeSpan.endFrom,
        notAfter = timeSpan.notAfter
      ),
      central = central.map(Event.Central.lifted),
      plusMinus = plusMinus.map(Event.PlusMinus.lifted),
      datingMethod = datingMethod.map(Event.DatingMethod.lifted),
      lat = lat.map(Place.Lat.lifted),
      lon = lon.map(Place.Lon.lifted),
      vei = vei.map(Event.CatalogueRecord.Vei.lifted),
      magnitude = magnitude.map(Event.CatalogueRecord.Magnitude.lifted),
      deaths = deaths.map(Event.CatalogueRecord.Deaths.lifted),
      historicity = Event.Historicity.lifted(historicity),
      description = description.map(Event.Description.lifted),
      names = names.map(Event.Names.lifted),
      wikidata = wikidata.map(Event.Wikidata.lifted),
      group = group.map(Event.CatalogueRecord.Group.lifted),
      raw = raw.map(Event.CatalogueRecord.Raw.lifted)
    )

object CatalogueRecordJson:
  def of(record: Event.CatalogueRecord): CatalogueRecordJson =
    CatalogueRecordJson(
      provider = Event.Catalogue.rawOf(record.provider),
      providerId = Event.CatalogueRecord.ProviderId.rawOf(record.providerId),
      url = record.url.fold("")(Event.CatalogueRecord.Url.rawOf),
      label = Event.Label.rawOf(record.label),
      kind = Event.Kind.rawOf(record.kind),
      timeSpan = CorrectionJson.TimeSpanJson(
        notBefore = record.timeSpan.notBefore,
        beginBy = record.timeSpan.beginBy,
        endFrom = record.timeSpan.endFrom,
        notAfter = record.timeSpan.notAfter
      ),
      lat = record.lat.map(Place.Lat.rawOf),
      lon = record.lon.map(Place.Lon.rawOf),
      historicity = Event.Historicity.rawOf(record.historicity),
      vei = record.vei.map(Event.CatalogueRecord.Vei.rawOf),
      magnitude = record.magnitude.map(Event.CatalogueRecord.Magnitude.rawOf),
      deaths = record.deaths.map(Event.CatalogueRecord.Deaths.rawOf),
      wikidata = record.wikidata.map(Event.Wikidata.rawOf),
      names = record.names.map(Event.Names.rawOf),
      description = record.description.map(Event.Description.rawOf),
      group = record.group.map(Event.CatalogueRecord.Group.rawOf),
      central = record.central.map(Event.Central.rawOf),
      plusMinus = record.plusMinus.map(Event.PlusMinus.rawOf),
      datingMethod = record.datingMethod.map(Event.DatingMethod.rawOf),
      raw = record.raw.map(Event.CatalogueRecord.Raw.rawOf)
    )

  def read(document: String): Option[Event.CatalogueRecord] =
    try Some(readFromString[CatalogueRecordJson](document).record)
    catch case _: JsonReaderException => None

  def written(record: Event.CatalogueRecord): String = writeToString(of(record))
