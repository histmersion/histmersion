package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.Url
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import scala.util.Try
import com.histmersion.util.storage.{Content, Files, Key, Location, Root, StorageProblem}
import scala.caps.SharedCapability
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

final class StorageBasemapStore(
    files: Files^,
    selected: Option[Key] = None,
    indexed: ConcurrentHashMap[Key, StorageBasemapStore.Indexed] = ConcurrentHashMap()
) extends BasemapStore,
      SharedCapability:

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
        val _ = indexed.remove(keyOf(layer))
        Right(None)
      case Some(stamp) =>
        Option(indexed.get(keyOf(layer))) match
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
                  val document = opened.toOption.flatMap(index => metadataDocument(index.header, reader))
                  val cached = StorageBasemapStore.Indexed(
                    stamp,
                    BasemapStore.Metadata(
                      BasemapStore.Bytes.lift.carried(stamp.size),
                      version,
                      opened.toOption.map(_.header),
                      opened.left.toOption.map(problem => Basemap.Text.lifted(problem.toString)),
                      opened.toOption.flatMap(index => document.flatMap(provenance(index.header, _))),
                      document
                        .flatMap(_.asObject.flatMap(_("attribution")).flatMap(_.asString))
                        .map(Basemap.Text.lifted)
                    ),
                    opened
                  )
                  val _ = indexed.put(keyOf(layer), cached)
                  Right(Some(cached))
              }
            }
    }

  private def metadataDocument(header: PmTiles.Header, reader: PmTiles.Reader^): Option[Json] =
    if PmTiles.ByteCount.rawOf(header.metadataLength) == 0L then None
    else
      for
        bytes <- reader.read(header.metadataOffset, header.metadataLength).toOption
        plain <- PmTiles.decompress(bytes, header.internalCompression).toOption
        json <- Try(readFromString[Json](Content.ofVector(plain).text)).toOption
      yield json

  private def provenance(header: PmTiles.Header, document: Json): Option[BasemapStore.Provenance] =
    document.asObject.flatMap(_("histmersion")).flatMap(_.asObject).map { mine =>
      val policy = Option.when(header.tileType == PmTiles.TileType.Mvt)(
        BasemapStore.VectorPolicy(
          if mine("keepAll").flatMap(_.asBoolean).contains(true) then Basemap.KeepAll.KeepAll
          else Basemap.KeepAll.Trim,
          mine("drop").flatMap(_.asString).map(Basemap.VectorDrop.lifted),
          mine("source").flatMap(_.asString).map(value => Url.lift.carried(Basemap.Text.lifted(value)))
        )
      )
      BasemapStore.Provenance(
        mine("build").flatMap(_.asString).orElse(mine("source").flatMap(_.asString)).map(Basemap.Text.lifted),
        mine("fetchedAt").flatMap(_.asString).map(Basemap.Text.lifted),
        policy
      )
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

  def usable: Either[Problems, Option[BasemapStore.Bytes]] =
    files.usable.map(_.map(BasemapStore.Bytes.lift.carried(_)))

  private def directory(problems: Problems): Boolean = problems.head match
    case StorageProblem.NotAFile(_, _) => true
    case _                             => false

  def statKey(key: Key): Either[Problems, Option[BasemapStore.Stat]] =
    files.stat(key) match
      case Left(problems) if directory(problems) => Right(None)
      case Left(problems)                        => Left(problems)
      case Right(found)                          =>
        Right(
          found.map(value =>
            BasemapStore.Stat(
              BasemapStore.Bytes.lift.carried(value.size),
              BasemapStore.Modified.lift.carried(value.modified)
            )
          )
        )

  def touch(key: Key, at: BasemapStore.Touched): Either[Problems, Unit] =
    files.touch(key, BasemapStore.Touched.rawOf(at))

  def deleteTree(key: Key): Either[Problems, BasemapStore.Bytes] =
    def size(at: Key): Either[Problems, Long] =
      statKey(at).flatMap {
        case Some(found) => Right(BasemapStore.Bytes.rawOf(found.bytes))
        case None        =>
          files
            .list(at)
            .flatMap(
              _.foldLeft[Either[Problems, Long]](Right(0L))((done, child) =>
                done.flatMap(total => size(child).map(_ + total))
              )
            )
      }
    size(key).flatMap { bytes =>
      files.delete(key).map { _ =>
        val _ = indexed.keySet().removeIf(candidate => candidate.segments.startsWith(key.segments))
        BasemapStore.Bytes.lifted(bytes)
      }
    }

  def at(key: Key): BasemapStore^ = StorageBasemapStore(files, Some(key), indexed)

  def children(prefix: Key): Either[Problems, Vector[Key]] = files.list(prefix)

  def keyOf(layer: Basemap.Layer): Key =
    selected.getOrElse(Key.lift.parsed(layer.file).getOrElse(Key.Root))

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

  def range(key: Key, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
    files.readRange(key, Files.Offset.lift.carried(offset), Files.Count.lift.carried(count)).map(_.toBytes.toVector)

  def copyTo(layer: Basemap.Layer, writer: BasemapStore.Writer^, block: PmTiles.ByteCount): Either[Problems, Unit] =
    files.stat(keyOf(layer)).flatMap {
      case None       => Left(NonEmptyVector.one(StorageProblem.Missing(files.location, keyOf(layer))))
      case Some(stat) =>
        val total = BasemapStore.Bytes.rawOf(BasemapStore.Bytes.lift.carried(stat.size))
        val limit = PmTiles.ByteCount.rawOf(block)
        if limit <= 0L || limit > Int.MaxValue.toLong then
          Left(NonEmptyVector.one(StorageProblem.InvalidRange(files.location, keyOf(layer))))
        else
          var at = 0L
          var result: Either[Problems, Unit] = Right(())
          while at < total && result.isRight do
            val count = (total - at).min(limit)
            result = files
              .readRange(
                keyOf(layer),
                Files.Offset.lift.carried(PmTiles.ByteOffset.lifted(at)),
                Files.Count.lift.carried(PmTiles.ByteCount.lifted(count))
              )
              .flatMap(content => writer.append(content.toBytes.toVector))
            at += count
          result
    }

  def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
    val adapted = new Files.Producer:
      def produce(writer: Files.Writer^): Either[Problems, Unit] =
        val sink = new BasemapStore.Writer:
          def append(bytes: Vector[Byte]): Either[Problems, Unit] = writer.append(Content.ofVector(bytes))
        producer.produce(sink)
    files.writeStreaming(keyOf(layer), adapted)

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
          val _ = indexed.remove(keyOf(layer))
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
  final private[basemap] case class Indexed(
      stamp: Files.Stat,
      metadata: BasemapStore.Metadata,
      opened: Either[PmTiles.Problem, PmTiles.Index]
  )

  def mount(location: Location, root: Root): Either[Problems, BasemapStore] =
    Files.mount(location, root) match
      case Right(files)   => Right(StorageBasemapStore(files))
      case Left(problems) => Left(problems)

  def inMemory: BasemapStore = StorageBasemapStore(Files.inMemory(Location.Basemap))
