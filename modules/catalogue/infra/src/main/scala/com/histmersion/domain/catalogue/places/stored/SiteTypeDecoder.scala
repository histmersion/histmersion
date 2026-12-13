package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place
import domain.catalogue.places.refinement.SiteType

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final class SiteTypeDecoder extends SiteType.Decoder, Place.Properties.Modern.Decoder:
  def modern(properties: Option[Place.Properties]): Place.Properties.Modern =
    val flag = properties
      .map(p => readFromString[Json](Place.Properties.rawOf(p)))
      .flatMap(_.asObject)
      .flatMap(_("modern"))
      .flatMap(_.asBoolean)
      .contains(true)
    if flag then Place.Properties.Modern.Present else Place.Properties.Modern.Absent

  def of(place: Place): Option[SiteType.Kind] =
    val obj = place.properties.map(p => readFromString[Json](Place.Properties.rawOf(p))).flatMap(_.asObject)
    def field(name: String): Option[SiteType.Token] =
      obj.flatMap(_(name)).flatMap(_.asString).map(SiteType.Token.lifted)
    val classes =
      obj.flatMap(_("p31")).flatMap(_.asArray).toVector.flatten.flatMap(_.asString).map(SiteType.Token.lifted)
    SiteType.of(
      place.kind,
      SiteType.Attributes(
        stored = place.siteType.map(value => SiteType.Token.lifted(Place.Entry.SiteType.rawOf(value))),
        featureTypes = field("feature_types"),
        fcode = field("fcode"),
        p31 = classes,
        importedClass = field("class")
      )
    )
