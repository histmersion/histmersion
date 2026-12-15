package com.histmersion
package domain.media.stored.exchange

import domain.catalogue.places.Place
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.Newtype
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Kind}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.HexFormat

import scala.collection.immutable.ArraySeq

type GeometryHex = GeometryHex.T
object GeometryHex extends Newtype[String, Pure]:
  private def invalid: Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))

  def of(geometry: Asset.Geometry): Either[Problems, GeometryHex] = geometry.fold(
    point = point =>
      Ewkb
        .write(
          Ewkb.Geometry.Point(
            Ewkb.Position(
              x = Ewkb.Coordinate.lift.carried(point.lon),
              y = Ewkb.Coordinate.lift.carried(point.lat)
            )
          )
        )
        .map(value => carry(Ewkb.Hex.text(value)))
        .toRight(invalid),
    shape = shape =>
      val hex = Raw.hex(shape)
      Ewkb
        .read(Ewkb.Hex.lift.carried(hex))
        .flatMap(Ewkb.write)
        .map(value => carry(Ewkb.Hex.text(value)))
        .toRight(invalid)
  )

  def geometry(value: GeometryHex): Either[Problems, Asset.Geometry] =
    Ewkb
      .read(Ewkb.Hex.lift.carried(value))
      .map {
        case Ewkb.Geometry.Point(point) =>
          Asset.Geometry.point(
            Place.Point(
              lat = Place.Lat.lift.carried(point.y),
              lon = Place.Lon.lift.carried(point.x)
            )
          )
        case _ => Asset.Geometry.stored(Raw.wkb(value), None, Asset.Geometry.Form.Shape)
      }
      .toRight(invalid)

  private object Raw extends Newtype[ArraySeq[Byte], Pure]:
    def hex(value: Asset.Geometry.Wkb): GeometryHex =
      GeometryHex.lift.carried(Text.of(unwrap(lift.carried(value)).map(HexFormat.of().toHexDigits(_)).mkString))
    def wkb(value: GeometryHex): Asset.Geometry.Wkb =
      Asset.Geometry.Wkb.lift.carried(carry(ArraySeq.from(HexFormat.of().parseHex(Text.raw(value)))))

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
    def raw(value: GeometryHex): String = unwrap(lift.carried(value))
