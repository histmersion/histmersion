package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import domain.kernel.time.Year

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import scala.util.Try

object CatalogueRecordJson:
  def read(raw: String): Option[Event.CatalogueRecord] =
    for
      json <- Try(readFromString[Json](raw)(using jsonValueCodec)).toOption
      obj <- json.asObject
    yield
      def str(field: String): Option[String] = obj(field).flatMap(_.asString)
      def num(field: String): Option[Long] = obj(field).flatMap(_.asNumber).map(_.toString.toLongOption).flatten
      def dbl(field: String): Option[Double] = obj(field).flatMap(_.asNumber).flatMap(_.toDouble)
      def strArray(field: String): Vector[String] =
        obj(field).flatMap(_.asArray).toVector.flatMap(_.flatMap(_.asString))
      def spanYear(field: String, span: hearth.kindlings.jsoniterjson.JsonObject): Option[Year] =
        span(field)
          .flatMap(_.asNumber)
          .map(_.toString.toLongOption)
          .flatten
          .flatMap(l => Year.lift.parsed(Event.RawYear.lifted(l)).toOption)
      val span = obj("timeSpan").flatMap(_.asObject).getOrElse(hearth.kindlings.jsoniterjson.JsonObject.empty)
      Event.CatalogueRecord(
        provider = Event.CatalogueRecord.Provider.lifted(str("provider").getOrElse("")),
        providerId = Event.CatalogueRecord.ProviderId.lifted(str("providerId").getOrElse("")),
        url = str("url").map(Event.CatalogueRecord.Url.lifted(_)),
        label = Event.Label.lifted(str("label").getOrElse("")),
        kind = Event.Kind.lifted(str("kind").getOrElse("event")),
        timeSpan = Event.TimeSpan(
          notBefore = spanYear("notBefore", span),
          beginBy = spanYear("beginBy", span),
          endFrom = spanYear("endFrom", span),
          notAfter = spanYear("notAfter", span)
        ),
        central = num("central").map(Event.Central.lifted(_)),
        plusMinus = num("plusMinus").map(Event.PlusMinus.lifted(_)),
        datingMethod = str("datingMethod").map(Event.DatingMethod.lifted(_)),
        lat = dbl("lat").map(Place.Lat.lifted(_)),
        lon = dbl("lon").map(Place.Lon.lifted(_)),
        vei = obj("vei").flatMap(_.asNumber).flatMap(_.toInt).map(Event.CatalogueRecord.Vei.lifted(_)),
        magnitude = dbl("magnitude").map(Event.CatalogueRecord.Magnitude.lifted(_)),
        deaths = num("deaths").map(Event.CatalogueRecord.Deaths.lifted(_)),
        historicity = Event.Historicity.lifted(str("historicity").getOrElse("attested")),
        description = str("description").map(Event.Description.lifted(_)),
        names = strArray("names").map(Event.Names.lifted(_)),
        wikidata = str("wikidata").map(Event.Wikidata.lifted(_)),
        group = str("group").map(Event.CatalogueRecord.Group.lifted(_)),
        raw = Event.CatalogueRecord.Raw.lifted(raw)
      )
