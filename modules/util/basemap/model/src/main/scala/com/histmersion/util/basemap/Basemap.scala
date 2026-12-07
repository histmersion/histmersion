package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.http.Url
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.caps.SharedCapability

object Basemap:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Text = carry(raw)
    private[basemap] def rawOf(value: Text): String = unwrap(value)

  enum Layer(val wire: Layer.Wire, val title: Layer.Title) derives CanEqual:
    case Vector extends Layer(Layer.Wire("vector"), Layer.Title("coast, water and land cover"))
    case Terrain extends Layer(Layer.Wire("terrain"), Layer.Title("relief"))
    case Labels extends Layer(Layer.Wire("labels"), Layer.Title("physical names"))
    case Bathymetry extends Layer(Layer.Wire("bathymetry"), Layer.Title("sea floor"))

    def file: Layer.File = Layer.File.lifted(Layer.Wire.rawOf(wire) + ".pmtiles")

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
            .map(layer => scala.Vector(layer))
            .toRight(unknownLayer(Wire.lifted(other)))

  type Zoom = PmTiles.Zoom
  val Zoom: PmTiles.Zoom.type = PmTiles.Zoom

  object Tile:
    type Column = PmTiles.TileColumn
    val Column: PmTiles.TileColumn.type = PmTiles.TileColumn
    type Row = PmTiles.TileRow
    val Row: PmTiles.TileRow.type = PmTiles.TileRow

  enum DryRun derives CanEqual:
    case DryRun, Apply

  final case class FetchQuery(layer: Layer.Wires, dryRun: DryRun)
  final case class RemoveQuery(layer: Layer.Wires)

  final case class Status(
      available: Status.Available,
      dir: Status.Dir,
      bbox: Status.Bbox,
      layers: Vector[LayerInfo],
      fetchCommand: Status.FetchCommand,
      running: Option[Status.Running],
      mapMaxZoom: Status.MapMaxZoom
  )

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
      error: Option[Text]
  )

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
    case Busy(target: Text)
    case MissingSource(layer: Layer.Wire)
    case FetchRefused(url: Url, at: Text)
    case FetchFailed(url: Url, at: Text, damage: Text)
    case UnreadablePath(at: Text, damage: Text)

    def outcome: Outcome = this match
      case UnknownLayer(_, _)   => Outcome.NotFound
      case Undownloaded(_, _)   => Outcome.NotFound
      case MissingSource(_)     => Outcome.Usage
      case Cancelled(_)         => Outcome.Conflict
      case Busy(_)              => Outcome.Conflict
      case FetchRefused(_, _)   => Outcome.Refused
      case FetchFailed(_, _, _) => Outcome.Unreachable
      case UnreadablePath(_, _) => Outcome.Usage

  private def one(problem: Problem): Problems = NonEmptyVector.one(problem)

  def unknownLayer(wire: Layer.Wire): Problems = one(Problem.UnknownLayer(wire, Layer.values.toVector.map(_.wire)))
