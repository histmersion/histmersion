package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Files, Key, Location, Root, StorageProblem}
import scala.caps.SharedCapability
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

final class StorageBasemapStore(files: Files^) extends BasemapStore, SharedCapability:
  private val indexed = ConcurrentHashMap[Basemap.Layer, StorageBasemapStore.Indexed]()

  private def readerOf(layer: Basemap.Layer): PmTiles.Reader^{this} = new PmTiles.Reader:
    def read(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[PmTiles.Problem, Vector[Byte]] =
      files
        .readRange(keyOf(layer), Files.Offset.lift.carried(offset), Files.Count.lift.carried(count))
        .map(_.toBytes.toVector)
        .left
        .map(problems => PmTiles.Problem.Read(PmTiles.Damage.lifted(problems.head.toString)))

  private def indexedLayer(layer: Basemap.Layer): Either[Problems, Option[StorageBasemapStore.Indexed]] =
    files.stat(keyOf(layer)).flatMap {
      case None =>
        val _ = indexed.remove(layer)
        Right(None)
      case Some(stamp) =>
        Option(indexed.get(layer)) match
          case Some(cached) if cached.stamp == stamp => Right(Some(cached))
          case _                                     =>
            val reader = readerOf(layer)
            val opened = PmTiles.Index.open(reader)
            val version = Basemap.Text.lift.carried(stamp.version)
            locally {
              files.stat(keyOf(layer)).flatMap { after =>
                if !after.contains(stamp) then
                  Left(
                    NonEmptyVector.one(
                      Basemap.Problem.UnreadablePath(
                        Basemap.Text.lifted(Basemap.Layer.File.rawOf(layer.file)),
                        Basemap.Text.lifted("the archive changed while it was indexed")
                      )
                    )
                  )
                else
                  val cached = StorageBasemapStore.Indexed(
                    stamp,
                    BasemapStore.Metadata(
                      BasemapStore.Bytes.lift.carried(stamp.size),
                      version,
                      opened.toOption.map(_.header),
                      opened.left.toOption.map(problem => Basemap.Text.lifted(problem.toString))
                    ),
                    opened
                  )
                  val _ = indexed.put(layer, cached)
                  Right(Some(cached))
              }
            }
    }

  def metadata(layer: Basemap.Layer): Either[Problems, Option[BasemapStore.Metadata]] =
    indexedLayer(layer).map(_.map(_.metadata))

  def tile(
      layer: Basemap.Layer,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Basemap.TileAnswer]] =
    indexedLayer(layer).flatMap {
      case None         => Right(None)
      case Some(cached) =>
        cached.opened
          .flatMap { index =>
            index.tile(zoom, x, y, readerOf(layer)).map {
              case None        => Some(Basemap.TileAnswer.Empty(index.header.tileType.mime))
              case Some(bytes) =>
                Some(
                  Basemap.TileAnswer.Found(
                    bytes,
                    index.header.tileType.mime,
                    Basemap.TileAnswer.GzipEncoded
                      .lifted(index.header.tileCompression == PmTiles.Compression.Gzip && PmTiles.isGzip(bytes))
                  )
                )
            }
          }
          .left
          .map(problem => NonEmptyVector.one(problem))
    }

  def where: BasemapStore.Where = BasemapStore.Where.lifted(files.location.productPrefix)

  def keyOf(layer: Basemap.Layer): Key =
    Key.lift.parsed(layer.file).getOrElse(Key.Root)

  def list: Either[Problems, Vector[Key]] = files.list(Key.Root)

  def read(layer: Basemap.Layer): Either[Problems, Option[Vector[Byte]]] =
    files.read(keyOf(layer)) match
      case Right(content) => Right(Some(content.toBytes.toVector))
      case Left(problems) =>
        problems.head match
          case StorageProblem.Missing(_, _) => Right(None)
          case _                            => Left(problems)

  def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit] =
    files.write(keyOf(layer), Content.ofVector(bytes))

  def writeParts(layer: Basemap.Layer, prefix: Vector[Byte], parts: BasemapStore.Parts^): Either[Problems, Unit] =
    val initial = AtomicReference[Option[Vector[Byte]]](Some(prefix))
    val chunks = new Files.Chunks:
      def next(): Either[Problems, Option[Content]] = initial.getAndSet(None) match
        case Some(bytes) => Right(Some(Content.ofVector(bytes)))
        case None        => parts.next().map(_.map(Content.ofVector))
    files.writeChunks(keyOf(layer), chunks)

  def delete(layer: Basemap.Layer): Either[Problems, BasemapStore.Bytes] =
    val key = keyOf(layer)
    files.stat(key).flatMap {
      case None        => Right(BasemapStore.Bytes.lifted(0L))
      case Some(stamp) =>
        files.delete(key).map { _ =>
          val _ = indexed.remove(layer)
          BasemapStore.Bytes.lift.carried(stamp.size)
        }
    }

  def open(layer: Basemap.Layer): Either[Problems, Option[PmTiles.File]] =
    read(layer).flatMap {
      case None        => Right(None)
      case Some(bytes) =>
        PmTiles.File.open(bytes).map(Some(_)).left.map(problem => NonEmptyVector.one(problem))
    }

object StorageBasemapStore:
  final private case class Indexed(
      stamp: Files.Stat,
      metadata: BasemapStore.Metadata,
      opened: Either[PmTiles.Problem, PmTiles.Index]
  )

  def mount(location: Location, root: Root): Either[Problems, BasemapStore] =
    Files.mount(location, root) match
      case Right(files)   => Right(StorageBasemapStore(files))
      case Left(problems) => Left(problems)

  def inMemory: BasemapStore = StorageBasemapStore(Files.inMemory(Location.Basemap))
