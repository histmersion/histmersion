package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object EventScale:
  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Raw = carry(raw)
    private[catalogue] def rawOf(value: Raw): String = unwrap(value)

  type HasParent = HasParent.T
  object HasParent extends Newtype[Boolean, Pure]:
    private[catalogue] def lifted(raw: Boolean): HasParent = carry(raw)
    private[catalogue] def rawOf(value: HasParent): Boolean = unwrap(value)

  def all: Vector[Event.Scale] = Vector(Event.Scale.Local, Event.Scale.Regional)

  def parse(raw: Raw): Option[Event.Scale] =
    norm(Raw.rawOf(raw)) match
      case "local"    => Some(Event.Scale.Local)
      case "regional" => Some(Event.Scale.Regional)
      case _          => None

  private[catalogue] def normKind(raw: String): String = norm(raw).replaceAll("[\\s-]+", "_")

  private def norm(raw: String): String = raw.trim.toLowerCase(Locale.ROOT)

  private def localKinds: Set[String] =
    Set(
      "battle",
      "naval_battle",
      "siege",
      "destruction",
      "construction",
      "founding",
      "eruption",
      "earthquake",
      "tsunami",
      "flood"
    )

  private def regionalKinds: Set[String] =
    Set(
      "migration",
      "technological_change",
      "cultural_shift",
      "era",
      "period",
      "reign",
      "war",
      "invasion",
      "collapse",
      "polity_formation",
      "drought",
      "climate_event",
      "epidemic",
      "famine"
    )

  def ofKind(kind: Event.Kind): Option[Event.Scale] = {
    val k = normKind(Event.Kind.rawOf(kind))
    if localKinds.contains(k) then Some(Event.Scale.Local)
    else if regionalKinds.contains(k) || k.endsWith("_era") then Some(Event.Scale.Regional)
    else None
  }

  def ofPlaceKind(placeKind: Place.Kind): Option[Event.Scale] =
    norm(Place.Kind.rawOf(placeKind)) match
      case "site" | "feature"             => Some(Event.Scale.Local)
      case "region" | "polity" | "people" => Some(Event.Scale.Regional)
      case _                              => None

  def ofGeometry(geometry: Event.Geometry): Option[Event.Scale] =
    geometryType(Event.Geometry.rawOf(geometry)).flatMap(ofGeometryType)

  private[catalogue] def ofGeometryType(raw: String): Option[Event.Scale] =
    norm(raw).replace("st_", "") match
      case "point"                    => Some(Event.Scale.Local)
      case "polygon" | "multipolygon" => Some(Event.Scale.Regional)
      case _                          => None

  private[catalogue] def geometryTypeOf(geometry: Event.Geometry): Option[String] =
    geometryType(Event.Geometry.rawOf(geometry))

  private def geometryType(geojson: String): Option[String] =
    "\"type\"\s*:\s*\"([^\"]+)\"".r.findFirstMatchIn(geojson).flatMap(m => Option(m.group(1)))

  def effective(
      stated: Option[Event.Scale],
      kind: Event.Kind,
      hasParent: HasParent,
      placeKind: Option[Place.Kind],
      geometryType: Option[String]
  ): Event.Scale =
    stated
      .flatMap(s => parse(Raw.lifted(Event.Scale.rawOf(s))))
      .orElse(ofKind(kind))
      .orElse(geometryType.flatMap(ofGeometryType))
      .orElse(placeKind.flatMap(ofPlaceKind))
      .orElse(Option.when(HasParent.rawOf(hasParent))(Event.Scale.Local))
      .getOrElse(Event.Scale.Local)
