package com.histmersion
package domain.catalogue.maptiles

import domain.kernel.problem.Problems
import kernel.boundary.raster.Mvt
import util.nonempty.NonEmptyVector

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

import scala.util.boundary
import scala.util.boundary.break

final class MvtWriter extends VectorTileWriter:
  def extent: TileGrid.Extent = TileGrid.Extent.lifted(Mvt.Extent.int(Mvt.extent))

  def etag(key: MapTileService.CacheKey): MapTileService.Etag =
    val digest =
      MessageDigest.getInstance("SHA-256").digest(MapTileService.CacheKey.rawOf(key).getBytes(StandardCharsets.UTF_8))
    MapTileService.Etag.lifted("\"" + HexFormat.of().formatHex(digest, 0, 12) + "\"")

  def encode(layer: MapTileService.Layer, features: TileFeatures): Either[Problems, Vector[Byte]] = boundary:
    val points = features.points.map { point =>
      val x = Mvt.X
        .coordinate(TileFeatures.X.rawOf(point.x))
        .fold(_ => break(Left(NonEmptyVector.one(MapTileService.Problem.InvalidCoordinate))), identity)
      val y = Mvt.Y
        .coordinate(TileFeatures.Y.rawOf(point.y))
        .fold(_ => break(Left(NonEmptyVector.one(MapTileService.Problem.InvalidCoordinate))), identity)
      val properties = point.properties.map { (key, value) =>
        val encoded = value match
          case TileFeatures.Value.Text(text)    => Mvt.Value.Text(Mvt.Text.lift.carried(text))
          case TileFeatures.Value.Whole(number) =>
            Mvt.Value.Integer(Mvt.Number.signed(TileFeatures.Whole.rawOf(number)))
          case TileFeatures.Value.Real(number) => Mvt.Value.Real(Mvt.Real.decimal(TileFeatures.Real.rawOf(number)))
        Mvt.Key.lift.carried(TileFeatures.Text.lifted(key.wire)) -> encoded
      }
      Mvt.Feature(Mvt.Kind.Point, Mvt.point(Mvt.Position(x, y)), properties)
    }
    Right(Mvt.tile(Vector(Mvt.Layer(Mvt.Name.lift.carried(TileFeatures.Text.lifted(layer.wire)), points))))
