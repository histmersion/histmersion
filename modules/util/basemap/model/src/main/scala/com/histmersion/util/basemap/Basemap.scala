package com.histmersion
package util.basemap

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.http.Url
import util.jobs.Job
import util.nonempty.NonEmptyVector
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.caps.SharedCapability

object Basemap:
  def jobKind: Job.Kinds.Entry = Job.Kinds.Entry(
    Job.Kind("basemap-fetch"),
    Job.Kinds.Name("Download the background map"),
    Job.Kinds.Stoppable.Yes
  )

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Text = carry(raw)
    private[basemap] def rawOf(value: Text): String = unwrap(value)

  type Language = Language.T
  object Language extends Newtype[String, Pure]

  enum Layer(val wire: Layer.Wire, val title: Layer.Title) derives CanEqual:
    case Vector extends Layer(Layer.Wire("vector"), Layer.Title("coast, water and land cover"))
    case Terrain extends Layer(Layer.Wire("terrain"), Layer.Title("relief"))
    case Labels extends Layer(Layer.Wire("labels"), Layer.Title("physical names"))
    case Bathymetry extends Layer(Layer.Wire("bathymetry"), Layer.Title("sea floor"))

    def file: Layer.File = Layer.File.lifted(Layer.Wire.rawOf(wire) + ".pmtiles")

    def archive: Key = Key.lift.parsed(file).getOrElse(Key.Root)

    def work: Key =
      Key.lift.parsed(Text.lifted("." + Layer.Wire.rawOf(wire) + ".part")).getOrElse(Key.Root)

    def cache: Key = this match
      case Layer.Terrain    => Key("terrain-cache")
      case Layer.Vector     => Key("vector-cache")
      case Layer.Bathymetry => Key("sea-cache")
      case Layer.Labels     => Key("labels-cache")

  object Layer:
    type Wires = Wires.T
    object Wires extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Wires = carry(raw)
      private[basemap] def rawOf(value: Wires): String = unwrap(value)

    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Wire = carry(raw)
      private[basemap] def rawOf(value: Wire): String = unwrap(value)
      extension (wire: Wire) def normalised: Wire = carry(unwrap(wire).trim.toLowerCase(Locale.ROOT))

    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Title = carry(raw)
      private[basemap] def rawOf(value: Title): String = unwrap(value)

    type File = File.T
    object File extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): File = carry(raw)
      private[basemap] def rawOf(value: File): String = unwrap(value)

    def parse(wire: Wire): Option[Layer] = values.find(_.wire == wire.normalised)

    def parseMany(wires: Wires): Either[Problems, Vector[Layer]] =
      Wires.rawOf(wires).trim.toLowerCase(Locale.ROOT) match
        case "" | "all" => Right(values.toVector)
        case other      =>
          parse(Wire.lifted(other))
            .map(layer => List(layer).toVector)
            .toRight(unknownLayer(Wire.lifted(other)))

  type Zoom = PmTiles.Zoom
  val Zoom: PmTiles.Zoom.type = PmTiles.Zoom

  object Tile:
    type Layers = Layers.T
    object Layers extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Layers = carry(raw)
      private[basemap] def rawOf(layers: Layers): String = unwrap(layers)

    type Keys = Keys.T
    object Keys extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Keys = carry(raw)
      private[basemap] def rawOf(keys: Keys): String = unwrap(keys)

    type Column = PmTiles.TileColumn
    val Column: PmTiles.TileColumn.type = PmTiles.TileColumn
    type Row = PmTiles.TileRow
    val Row: PmTiles.TileRow.type = PmTiles.TileRow

  enum DryRun derives CanEqual:
    case DryRun, Apply

  type VectorDrop = VectorDrop.T
  object VectorDrop extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): VectorDrop = carry(raw)
    private[basemap] def rawOf(drop: VectorDrop): String = unwrap(drop)

  enum KeepAll derives CanEqual:
    case KeepAll, Trim

  enum Cache derives CanEqual:
    case Clear, Keep

  final case class FetchQuery(
      layer: Layer.Wires,
      dryRun: DryRun,
      bbox: Option[Status.Bbox] = None,
      maxZoom: Option[Zoom] = None,
      terrainMaxZoom: Option[Zoom] = None,
      keepAll: KeepAll = KeepAll.Trim,
      focus: Option[Focus.Name] = None
  )
  final case class RemoveQuery(layer: Layer.Wires, focus: Option[Focus.Name] = None, cache: Cache = Cache.Keep)

  final case class Focus(
      name: Focus.Name,
      file: LayerInfo.File,
      bytes: LayerInfo.Bytes,
      bbox: LayerInfo.Bbox,
      minZoom: Zoom,
      maxZoom: Zoom,
      tiles: LayerInfo.Tiles,
      fetchedAt: Option[Text],
      version: Text
  )

  object Focus:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Name = carry(raw)
      private[basemap] def rawOf(name: Name): String = unwrap(name)

      def validated(name: Name): Either[Problems, Name] =
        val text = unwrap(name).trim.toLowerCase(Locale.ROOT)
        if text.matches("[a-z0-9][a-z0-9-]{0,40}") then Right(carry(text))
        else
          Left(
            one(
              Problem.UnreadablePath(
                at = Text.lifted("focus"),
                damage = Text.lifted("expected a name of at most 41 lowercase letters, digits or hyphens")
              )
            )
          )

    def region(spec: Text): Either[Problems, (Name, Status.Bbox)] =
      Text.rawOf(spec).trim.split("\\s+", 2).toVector match
        case Vector(name, bounds) =>
          for
            validName <- Name.validated(Name.lifted(name))
            box <- PmTilesExtract.bounds(Status.Bbox.lifted(bounds.replace(" ", "")))
          yield validName -> box.bbox
        case _ =>
          Left(
            one(
              Problem.UnreadablePath(
                at = Text.lifted("focusRegions"),
                damage = Text.lifted("expected name west,south,east,north")
              )
            )
          )

    def nameOf(box: Status.Bbox): Name =
      val raw = Status.Bbox.rawOf(box).trim
      val coordinates = if raw.equalsIgnoreCase("world") then Vector(-180.0, -85.05, 180.0, 85.05)
      else raw.split(',').toVector.flatMap(_.trim.toDoubleOption)
      Name.lifted(
        "bbox-" + coordinates
          .map(value =>
            BigDecimal(value)
              .setScale(2, BigDecimal.RoundingMode.HALF_UP)
              .bigDecimal
              .stripTrailingZeros
              .toPlainString
              .replace("-", "m")
              .replace(".", "p")
          )
          .mkString("-")
      )

    def work(name: Name): Key =
      Key.lift.parsed(Text.lifted(".terrain-focus-" + Name.rawOf(name) + ".part")).getOrElse(Key.Root)

    def key(name: Name): Key =
      Key.lift.parsed(Text.lifted(s"terrain-focus/${Name.rawOf(name)}.pmtiles")).getOrElse(Key.Root)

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
  )

  final case class Region(name: Focus.Name, bbox: Status.Bbox)

  final case class StyleState(id: StyleState.Id, name: StyleState.Name, missing: Vector[Text])

  object StyleState:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Id = carry(raw)
      private[basemap] def rawOf(value: Id): String = unwrap(value)

    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Name = carry(raw)
      private[basemap] def rawOf(value: Name): String = unwrap(value)

  object Status:
    enum Available derives CanEqual:
      case Available, Unavailable

    type Dir = Dir.T
    object Dir extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Dir = carry(raw)
      private[basemap] def rawOf(value: Dir): String = unwrap(value)

    type Bbox = Bbox.T
    object Bbox extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Bbox = carry(raw)
      private[basemap] def rawOf(value: Bbox): String = unwrap(value)

    type FetchCommand = FetchCommand.T
    object FetchCommand extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): FetchCommand = carry(raw)
      private[basemap] def rawOf(value: FetchCommand): String = unwrap(value)

    type Running = Running.T
    object Running extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Running = carry(raw)
      private[basemap] def rawOf(value: Running): String = unwrap(value)

    type MapMaxZoom = MapMaxZoom.T
    object MapMaxZoom extends Newtype[Int, Pure]:
      private[basemap] def lifted(raw: Int): MapMaxZoom = carry(raw)
      private[basemap] def rawOf(value: MapMaxZoom): Int = unwrap(value)

    type FreeBytes = FreeBytes.T
    object FreeBytes extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): FreeBytes = carry(raw)
      private[basemap] def rawOf(value: FreeBytes): Long = unwrap(value)

    type Hints = Hints.T
    object Hints extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Hints = carry(raw)
      private[basemap] def rawOf(value: Hints): String = unwrap(value)

  final case class LayerInfo(
      layer: Layer.Wire,
      present: LayerInfo.Present,
      file: LayerInfo.File,
      bytes: LayerInfo.Bytes,
      minZoom: Option[LayerInfo.MinZoom],
      maxZoom: Option[LayerInfo.MaxZoom],
      bbox: Option[LayerInfo.Bbox],
      tiles: Option[LayerInfo.Tiles],
      tileType: Option[LayerInfo.TileType],
      attribution: LayerInfo.Attribution,
      version: Option[LayerInfo.Version],
      error: Option[Text],
      focus: Vector[Focus] = Vector.empty,
      source: Option[Text] = None,
      fetchedAt: Option[Text] = None,
      kept: Option[Text] = None,
      dropped: Vector[Text] = Vector.empty,
      onDemand: Option[OnDemand] = None
  )

  final case class OnDemand(
      enabled: BasemapService.Demand.Enabled,
      maxZoom: Zoom,
      dir: Status.Dir,
      tiles: LayerInfo.Tiles,
      bytes: BasemapStore.Bytes,
      maxBytes: BasemapService.Demand.Bytes,
      offlineUntil: Option[OnDemand.OfflineUntil]
  )

  object OnDemand:
    type OfflineUntil = OfflineUntil.T
    object OfflineUntil extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): OfflineUntil = carry(raw)
      private[basemap] def rawOf(value: OfflineUntil): String = unwrap(value)

  object LayerInfo:
    enum Present derives CanEqual:
      case Present, Absent

    type File = File.T
    object File extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): File = carry(raw)
      private[basemap] def rawOf(value: File): String = unwrap(value)

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): Bytes = carry(raw)
      private[basemap] def rawOf(value: Bytes): Long = unwrap(value)

    type MinZoom = PmTiles.Zoom
    val MinZoom: PmTiles.Zoom.type = PmTiles.Zoom

    type MaxZoom = PmTiles.Zoom
    val MaxZoom: PmTiles.Zoom.type = PmTiles.Zoom

    type Bbox = Bbox.T
    object Bbox extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Bbox = carry(raw)
      private[basemap] def rawOf(value: Bbox): String = unwrap(value)

    type Tiles = Tiles.T
    object Tiles extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): Tiles = carry(raw)
      private[basemap] def rawOf(value: Tiles): Long = unwrap(value)

    type TileType = TileType.T
    object TileType extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): TileType = carry(raw)
      private[basemap] def rawOf(value: TileType): String = unwrap(value)

    type Attribution = Attribution.T
    object Attribution extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Attribution = carry(raw)
      private[basemap] def rawOf(value: Attribution): String = unwrap(value)

    type Version = Version.T
    object Version extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Version = carry(raw)
      private[basemap] def rawOf(value: Version): String = unwrap(value)

  final case class Removed(removed: Vector[Removed.Value], bytes: Removed.Bytes)

  object Removed:
    type Value = Value.T
    object Value extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Value = carry(raw)
      private[basemap] def rawOf(value: Value): String = unwrap(value)

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): Bytes = carry(raw)
      private[basemap] def rawOf(value: Bytes): Long = unwrap(value)

  sealed trait TileAnswer derives CanEqual

  object TileAnswer:
    type GzipEncoded = GzipEncoded.T
    object GzipEncoded extends Newtype[Boolean, Pure]:
      private[basemap] def lifted(raw: Boolean): GzipEncoded = carry(raw)
      private[basemap] def rawOf(value: GzipEncoded): Boolean = unwrap(value)

    final case class Found(bytes: Vector[Byte], mime: PmTiles.TileType.Mime, gzipEncoded: GzipEncoded)
        extends TileAnswer
    final case class Empty(mime: PmTiles.TileType.Mime) extends TileAnswer

    def found(answer: TileAnswer): Option[Found] = answer match
      case held @ Found(_, _, _) => Some(held)
      case Empty(_)              => None

  final case class LayerFetch(layer: Layer, bytes: LayerFetch.Bytes, sha256: Option[Text], written: LayerFetch.Written)

  object LayerFetch:
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): Bytes = carry(raw)
      private[basemap] def rawOf(value: Bytes): Long = unwrap(value)

    type Written = Written.T
    object Written extends Newtype[Boolean, Pure]:
      private[basemap] def lifted(raw: Boolean): Written = carry(raw)
      private[basemap] def rawOf(value: Written): Boolean = unwrap(value)

  trait Cancellation extends SharedCapability:
    def state: Cancellation.State

  object Cancellation:
    enum State derives CanEqual:
      case Active, Cancelled

    def never: Cancellation = new Cancellation:
      def state: Cancellation.State = State.Active

  trait Fetch extends SharedCapability:
    def demandStatus(source: BasemapService.LayerSource, store: BasemapStore^): Either[Problems, Option[OnDemand]]

    def tile(
        source: BasemapService.LayerSource,
        store: BasemapStore^,
        zoom: Zoom,
        x: Tile.Column,
        y: Tile.Row
    ): Either[Problems, Option[TileAnswer]]
    def transfer(
        source: BasemapService.LayerSource,
        store: BasemapStore^,
        dryRun: DryRun,
        cancellation: Cancellation^
    ): Either[Problems, LayerFetch]

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownLayer(unknown: Layer.Wire, available: Vector[Layer.Wire])
    case Undownloaded(layer: Layer.Title, command: Text)
    case Cancelled(layer: Layer.Wire)
    case Offline(layer: Layer.Wire)
    case Busy(target: Text)
    case MissingSource(layer: Layer.Wire)
    case FetchRefused(url: Url, at: Text)
    case FetchFailed(url: Url, at: Text, damage: Text)
    case UnreadablePath(at: Text, damage: Text)
    case Space(need: BasemapStore.Bytes, free: BasemapStore.Bytes, minimum: BasemapStore.Bytes)

    def outcome: Outcome = this match
      case UnknownLayer(_, _)   => Outcome.NotFound
      case Undownloaded(_, _)   => Outcome.NotFound
      case MissingSource(_)     => Outcome.Usage
      case Cancelled(_)         => Outcome.Conflict
      case Offline(_)           => Outcome.Unreachable
      case Busy(_)              => Outcome.Conflict
      case FetchRefused(_, _)   => Outcome.Refused
      case FetchFailed(_, _, _) => Outcome.Unreachable
      case UnreadablePath(_, _) => Outcome.Usage
      case Space(_, _, _)       => Outcome.Refused

  private def one(problem: Problem): Problems = NonEmptyVector.one(problem)

  def unknownLayer(wire: Layer.Wire): Problems = one(Problem.UnknownLayer(wire, Layer.values.toVector.map(_.wire)))
