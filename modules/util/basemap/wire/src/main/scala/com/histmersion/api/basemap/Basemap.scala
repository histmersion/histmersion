package com.histmersion.api.basemap

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Basemap:
  type LayerWire = LayerWire.T
  object LayerWire extends Newtype[String, Pure]

  enum DryRun derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("true") case DryRun
    @named("false") case Apply

  final case class FetchPlan(layers: Vector[LayerWire], dryRun: DryRun) derives CanEqual, KindlingsJsonValueCodec

  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]

  object Tile:
    type Column = Column.T
    object Column extends Newtype[Long, Pure]

    type Row = Row.T
    object Row extends Newtype[Long, Pure]

    type ContentType = ContentType.T
    object ContentType extends Newtype[String, Pure]

    type ContentEncoding = ContentEncoding.T
    object ContentEncoding extends Newtype[String, Pure]

    type CacheControl = CacheControl.T
    object CacheControl extends Newtype[String, Pure]

  final case class LayerInfo(
      layer: LayerWire,
      present: LayerInfo.Present,
      file: LayerInfo.File,
      bytes: LayerInfo.Bytes,
      minZoom: Option[Zoom],
      maxZoom: Option[Zoom],
      bbox: Option[LayerInfo.Bbox],
      tiles: Option[LayerInfo.Tiles],
      tileType: Option[LayerInfo.TileType],
      attribution: LayerInfo.Attribution,
      version: Option[LayerInfo.Version],
      error: Option[LayerInfo.Error]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object LayerInfo:
    enum Present derives CanEqual:
      case Present, Absent

    type File = File.T
    object File extends Newtype[String, Pure]

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]

    type Bbox = Bbox.T
    object Bbox extends Newtype[String, Pure]

    type Tiles = Tiles.T
    object Tiles extends Newtype[Long, Pure]

    type TileType = TileType.T
    object TileType extends Newtype[String, Pure]

    type Attribution = Attribution.T
    object Attribution extends Newtype[String, Pure]

    type Version = Version.T
    object Version extends Newtype[String, Pure]

    type Error = Error.T
    object Error extends Newtype[String, Pure]

  final case class Status(
      available: Status.Available,
      dir: Status.Dir,
      bbox: Status.Bbox,
      layers: Vector[LayerInfo],
      fetchCommand: Status.FetchCommand,
      running: Option[Status.Running],
      mapMaxZoom: Status.MapMaxZoom
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object Status:
    enum Available derives CanEqual:
      case Available, Unavailable

    type Dir = Dir.T
    object Dir extends Newtype[String, Pure]

    type Bbox = Bbox.T
    object Bbox extends Newtype[String, Pure]

    type FetchCommand = FetchCommand.T
    object FetchCommand extends Newtype[String, Pure]

    type Running = Running.T
    object Running extends Newtype[String, Pure]

    type MapMaxZoom = MapMaxZoom.T
    object MapMaxZoom extends Newtype[Int, Pure]

  final case class Removed(removed: Vector[Removed.Value], bytes: Removed.Bytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object Removed:
    type Value = Value.T
    object Value extends Newtype[String, Pure]

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]
