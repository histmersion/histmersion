package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.util.http.Url
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability
import java.security.MessageDigest
import hearth.kindlings.optics.syntax.*

trait BasemapService extends SharedCapability:
  def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status]
  def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed]
  def tile(
      layer: Basemap.Layer.Wire,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Basemap.TileAnswer]
  def fetchLayer(
      layer: Basemap.Layer,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
  ): Either[Problems, Basemap.LayerFetch]

object BasemapService:
  final case class LayerSource(
      layer: Basemap.Layer,
      url: Url,
      attribution: Basemap.Text,
      listing: Option[Listing] = None,
      maximum: Option[PmTiles.Zoom] = None,
      bbox: Basemap.Status.Bbox = Basemap.Status.Bbox("world")
  )
  final case class Listing(url: Url, build: Basemap.Text)

  final case class Site(
      dir: Basemap.Status.Dir,
      bbox: Basemap.Status.Bbox,
      fetchCommand: Basemap.Status.FetchCommand,
      mapMaxZoom: Basemap.Status.MapMaxZoom,
      tileCacheSeconds: TileCacheSeconds,
      sources: Vector[LayerSource]
  ):
    def sourceOf(layer: Basemap.Layer): Option[LayerSource] = sources.find(_.layer == layer)

  type TileCacheSeconds = TileCacheSeconds.T
  object TileCacheSeconds extends Newtype[Int, Pure]:
    private[basemap] def lifted(raw: Int): TileCacheSeconds = carry(raw)
    private[basemap] def rawOf(value: TileCacheSeconds): Int = unwrap(value)

  def apply(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site): BasemapService =
    Implementation(store = store, fetch = fetch, site = site)

  def sha256(bytes: Vector[Byte]): Basemap.Text =
    val digest = MessageDigest.getInstance("SHA-256")
    bytes.foreach(byte => digest.update(byte))
    Basemap.Text.lifted(digest.digest().map(byte => f"${byte & 0xff}%02x").mkString)

  private def one(problem: Basemap.Problem): Problems = NonEmptyVector.one(problem)

  private def bboxText(header: PmTiles.Header): String =
    s"${PmTiles.Header.E7.rawOf(header.minLon)},${PmTiles.Header.E7.rawOf(header.minLat)}," +
      s"${PmTiles.Header.E7.rawOf(header.maxLon)},${PmTiles.Header.E7.rawOf(header.maxLat)}"

  class InMemory(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site) extends BasemapService:
    def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status] =
      val layers = Basemap.Layer.values.toVector.map { layer =>
        val file = s"${BasemapStore.Where.rawOf(store.where)}/${Basemap.Layer.File.rawOf(layer.file)}"
        store.metadata(layer) match
          case Left(problems) =>
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Absent,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lifted(0L),
              minZoom = None,
              maxZoom = None,
              bbox = None,
              tiles = None,
              tileType = None,
              attribution = attributionOf(layer),
              version = None,
              error = Some(Basemap.Text.lifted(problems.head.toString))
            )
          case Right(None) =>
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Absent,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lifted(0L),
              minZoom = None,
              maxZoom = None,
              bbox = None,
              tiles = None,
              tileType = None,
              attribution = attributionOf(layer),
              version = None,
              error = None
            )
          case Right(Some(metadata)) =>
            val header = metadata.header
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Present,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lift.carried(metadata.bytes),
              minZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.minZoom))),
              maxZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.maxZoom))),
              bbox = header.map(h => Basemap.LayerInfo.Bbox.lifted(bboxText(h))),
              tiles =
                header.map(h => Basemap.LayerInfo.Tiles.lifted(PmTiles.Header.AddressedTiles.rawOf(h.addressedTiles))),
              tileType =
                header.map(h => Basemap.LayerInfo.TileType.lifted(PmTiles.TileType.Mime.rawOf(h.tileType.mime))),
              attribution = attributionOf(layer),
              version = Some(Basemap.LayerInfo.Version.lift.carried(metadata.version)),
              error = metadata.error
            )
      }
      val available =
        layers.exists(info =>
          info.layer == Basemap.Layer.Vector.wire && info.present == Basemap.LayerInfo.Present.Present &&
            info.error.isEmpty
        )
      Right(
        Basemap.Status(
          available = if available then Basemap.Status.Available.Available else Basemap.Status.Available.Unavailable,
          dir = Basemap.Status.Dir.lifted("Basemap"),
          bbox = site.bbox,
          layers = layers,
          fetchCommand = site.fetchCommand,
          running = running,
          mapMaxZoom = site.mapMaxZoom
        )
      )

    private def attributionOf(layer: Basemap.Layer): Basemap.LayerInfo.Attribution =
      Basemap.LayerInfo.Attribution.lifted(
        site.sourceOf(layer).fold("")(source => Basemap.Text.rawOf(source.attribution))
      )

    def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed] =
      Basemap.Layer.parseMany(query.layer).flatMap { layers =>
        layers
          .foldLeft[Either[Problems, Vector[(String, Long)]]](Right(Vector.empty)) { (acc, layer) =>
            acc.flatMap { removed =>
              store.delete(layer).map { bytes =>
                removed :+ (s"${BasemapStore.Where.rawOf(store.where)}/${Basemap.Layer.File.rawOf(layer.file)}" -> BasemapStore.Bytes
                  .rawOf(bytes))
              }
            }
          }
          .map { removed =>
            Basemap.Removed(
              removed = removed.map(entry => Basemap.Removed.Value.lifted(entry._1)).toVector,
              bytes = Basemap.Removed.Bytes.lifted(removed.map(_._2).sum)
            )
          }
      }

    def tile(
        wire: Basemap.Layer.Wire,
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row
    ): Either[Problems, Basemap.TileAnswer] =
      Basemap.Layer.parse(wire) match
        case None        => Left(Basemap.unknownLayer(wire))
        case Some(layer) =>
          store.tile(layer, zoom, x, y).flatMap {
            case Some(answer) => Right(answer)
            case None         =>
              Left(
                one(
                  Basemap.Problem.Undownloaded(
                    layer.title,
                    Basemap.Text.lifted(Basemap.Status.FetchCommand.rawOf(site.fetchCommand))
                  )
                )
              )
          }

    def fetchLayer(
        layer: Basemap.Layer,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
    ): Either[Problems, Basemap.LayerFetch] =
      site.sourceOf(layer) match
        case None =>
          Left(one(Basemap.Problem.MissingSource(layer.wire)))
        case Some(source) =>
          fetch.transfer(source.modify(_.bbox).setTo(site.bbox), store, dryRun, cancellation)

  final private class Implementation(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site)
      extends InMemory(store = store, fetch = fetch, site = site)
