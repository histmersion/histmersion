package com.histmersion
package api.basemap

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Basemap:
  type LayerWire = LayerWire.T
  object LayerWire extends Newtype[String, Pure]

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]:
    val DryRun: T = carry(raw = true)
    val Apply: T = carry(raw = false)

  type KeepAll = KeepAll.T
  object KeepAll extends Newtype[Boolean, Pure]:
    val KeepAll: T = carry(raw = true)
    val Trim: T = carry(raw = false)

  type Cache = Cache.T
  object Cache extends Newtype[Boolean, Pure]:
    val Clear: T = carry(raw = true)
    val Keep: T = carry(raw = false)

  final case class RemoveQuery(layer: LayerWire, focus: Option[FocusName], cache: Cache) derives CanEqual

  type FocusName = FocusName.T
  object FocusName extends Newtype[String, Pure]

  final case class FetchQuery(
      layer: LayerWire,
      maxZoom: Option[Zoom],
      terrainMaxZoom: Option[Zoom],
      bbox: Option[Status.Bbox],
      dryRun: DryRun,
      keepAll: KeepAll,
      focus: Option[FocusName]
  ) derives CanEqual,
        KindlingsJsonValueCodec

  final case class FetchPlan(layers: Vector[LayerWire], dryRun: DryRun, query: Option[FetchQuery])
      derives CanEqual,
        KindlingsJsonValueCodec

  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]

  object Tile:
    type Layers = Layers.T
    object Layers extends Newtype[String, Pure]
    type Keys = Keys.T
    object Keys extends Newtype[String, Pure]
    type Version = Version.T
    object Version extends Newtype[String, Pure]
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
      error: Option[LayerInfo.Error],
      focus: Vector[Focus],
      source: Option[LayerInfo.Source],
      fetchedAt: Option[LayerInfo.FetchedAt],
      kept: Option[LayerInfo.Kept],
      dropped: Vector[LayerInfo.Dropped],
      onDemand: Option[OnDemand]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  final case class OnDemand(
      enabled: OnDemand.Enabled,
      maxZoom: Zoom,
      dir: Status.Dir,
      tiles: LayerInfo.Tiles,
      bytes: LayerInfo.Bytes,
      maxBytes: OnDemand.MaxBytes,
      offlineUntil: Option[OnDemand.OfflineUntil]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object OnDemand:
    type Enabled = Enabled.T
    object Enabled extends Newtype[Boolean, Pure]:
      val Enabled: T = carry(raw = true)
      val Disabled: T = carry(raw = false)

    type MaxBytes = MaxBytes.T
    object MaxBytes extends Newtype[Long, Pure]

    type OfflineUntil = OfflineUntil.T
    object OfflineUntil extends Newtype[String, Pure]

  final case class Focus(
      name: FocusName,
      file: LayerInfo.File,
      bytes: LayerInfo.Bytes,
      bbox: LayerInfo.Bbox,
      minZoom: Zoom,
      maxZoom: Zoom,
      tiles: LayerInfo.Tiles,
      fetchedAt: Option[LayerInfo.FetchedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object LayerInfo:
    type Present = Present.T
    object Present extends Newtype[Boolean, Pure]:
      val Present: T = carry(raw = true)
      val Absent: T = carry(raw = false)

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

    type Source = Source.T
    object Source extends Newtype[String, Pure]
    type FetchedAt = FetchedAt.T
    object FetchedAt extends Newtype[String, Pure]
    type Kept = Kept.T
    object Kept extends Newtype[String, Pure]
    type Dropped = Dropped.T
    object Dropped extends Newtype[String, Pure]

    type Error = Error.T
    object Error extends Newtype[String, Pure]

  final case class Status(
      available: Status.Available,
      dir: Status.Dir,
      bbox: Status.Bbox,
      layers: Vector[LayerInfo],
      fetchCommand: Status.FetchCommand,
      running: Option[Status.Running],
      mapMaxZoom: Status.MapMaxZoom,
      freeBytes: Status.FreeBytes,
      hints: Vector[Status.Hints],
      styles: Vector[StyleState],
      regions: Vector[Region]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  final case class Region(name: FocusName, bbox: Status.Bbox) derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual

  final case class StyleState(id: StyleState.Id, name: StyleState.Name, missing: Vector[LayerInfo.Dropped])
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object StyleState:
    type Id = Id.T
    object Id extends Newtype[String, Pure]
    type Name = Name.T
    object Name extends Newtype[String, Pure]

  object Status:
    type Available = Available.T
    object Available extends Newtype[Boolean, Pure]:
      val Available: T = carry(raw = true)
      val Unavailable: T = carry(raw = false)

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

    type FreeBytes = FreeBytes.T
    object FreeBytes extends Newtype[Long, Pure]

    type Hints = Hints.T
    object Hints extends Newtype[String, Pure]

  final case class Removed(removed: Vector[Removed.Value], bytes: Removed.Bytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object Removed:
    type Value = Value.T
    object Value extends Newtype[String, Pure]

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]
