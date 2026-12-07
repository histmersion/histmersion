package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.util.http.Url
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability
import java.security.MessageDigest

trait BasemapService extends SharedCapability:
  def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status]
  def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed]
  def tile(
      layer: Basemap.Layer.Wire,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Basemap.TileAnswer]
  def fetchLayer(layer: Basemap.Layer, dryRun: Basemap.DryRun): Either[Problems, Basemap.LayerFetch]

object BasemapService:
  final case class LayerSource(layer: Basemap.Layer, url: Url, attribution: Basemap.Text)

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
        store.read(layer) match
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
          case Right(Some(bytes)) =>
            val opened = store.open(layer)
            val header = opened match
              case Right(Some(found)) => Some(found.header)
              case _                  => None
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Present,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lifted(bytes.length.toLong),
              minZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.minZoom))),
              maxZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.maxZoom))),
              bbox = header.map(h => Basemap.LayerInfo.Bbox.lifted(bboxText(h))),
              tiles =
                header.map(h => Basemap.LayerInfo.Tiles.lifted(PmTiles.Header.AddressedTiles.rawOf(h.addressedTiles))),
              tileType =
                header.map(h => Basemap.LayerInfo.TileType.lifted(PmTiles.TileType.Mime.rawOf(h.tileType.mime))),
              attribution = attributionOf(layer),
              version = Some(Basemap.LayerInfo.Version.lifted(Basemap.Text.rawOf(BasemapService.sha256(bytes)))),
              error = opened.left.toOption.map(_.head).map(problem => Basemap.Text.lifted(problem.toString))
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
          dir = site.dir,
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
          store.open(layer) match
            case Left(problems) => Left(problems)
            case Right(None)    =>
              Left(
                one(
                  Basemap.Problem.Undownloaded(
                    layer.title,
                    Basemap.Text.lifted(Basemap.Status.FetchCommand.rawOf(site.fetchCommand))
                  )
                )
              )
            case Right(Some(file)) =>
              file.tile(zoom, x, y).left.map(problem => NonEmptyVector.one(problem)) match
                case Left(problems)     => Left(problems)
                case Right(None)        => Right(Basemap.TileAnswer.Empty(file.header.tileType.mime))
                case Right(Some(found)) =>
                  Right(
                    Basemap.TileAnswer.Found(
                      bytes = found,
                      mime = file.header.tileType.mime,
                      gzipEncoded = Basemap.TileAnswer.GzipEncoded.lifted(
                        file.header.tileCompression == PmTiles.Compression.Gzip && PmTiles.isGzip(found)
                      )
                    )
                  )

    def fetchLayer(layer: Basemap.Layer, dryRun: Basemap.DryRun): Either[Problems, Basemap.LayerFetch] =
      site.sourceOf(layer) match
        case None =>
          Left(one(Basemap.Problem.MissingSource(layer.wire)))
        case Some(source) =>
          fetch.fetch(source).flatMap { bytes =>
            dryRun match
              case Basemap.DryRun.DryRun =>
                Right(
                  Basemap.LayerFetch(
                    layer = layer,
                    bytes = Basemap.LayerFetch.Bytes.lifted(bytes.length.toLong),
                    sha256 = sha256(bytes),
                    written = Basemap.LayerFetch.Written.lifted(raw = false)
                  )
                )
              case Basemap.DryRun.Apply =>
                store.write(layer, bytes).map { _ =>
                  Basemap.LayerFetch(
                    layer = layer,
                    bytes = Basemap.LayerFetch.Bytes.lifted(bytes.length.toLong),
                    sha256 = sha256(bytes),
                    written = Basemap.LayerFetch.Written.lifted(raw = true)
                  )
                }
          }

  final private class Implementation(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site)
      extends InMemory(store = store, fetch = fetch, site = site)
