package com.histmersion.util.basemap

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.raster.PmTilesLayout
import com.histmersion.util.storage.Key
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.nio.charset.StandardCharsets
import scala.collection.mutable.{ArrayBuffer, HashMap}

object GeneratedArchive:
  enum Part:
    case Inline(bytes: Vector[Byte])
    case Staged(key: Key, length: PmTiles.Entry.Length, sha256: Tile.Sha256, offset: Option[PmTiles.ByteOffset] = None)

  final case class Tile private (
      id: PmTiles.Entry.TileId,
      length: PmTiles.Entry.Length,
      sha256: Tile.Sha256,
      part: Part
  )
  object Tile:
    type Sha256 = Sha256.T
    object Sha256 extends Newtype[String, Pure]:
      private[basemap] def of(bytes: Vector[Byte]): Sha256 = lift.carried(BasemapService.sha256(bytes))

    def inline(id: PmTiles.Entry.TileId, bytes: Vector[Byte]): Tile =
      new Tile(id, PmTiles.Entry.Length.lifted(bytes.size), Sha256.of(bytes), Part.Inline(bytes))

    def staged(id: PmTiles.Entry.TileId, key: Key, bytes: Vector[Byte]): Tile =
      val length = PmTiles.Entry.Length.lifted(bytes.size)
      val digest = Sha256.of(bytes)
      new Tile(id, length, digest, Part.Staged(key = key, length = length, sha256 = digest))

    def sliced(id: PmTiles.Entry.TileId, key: Key, offset: PmTiles.ByteOffset, bytes: Vector[Byte]): Tile =
      val length = PmTiles.Entry.Length.lifted(bytes.size)
      val digest = Sha256.of(bytes)
      new Tile(id, length, digest, Part.Staged(key = key, length = length, sha256 = digest, offset = Some(offset)))

    def at(tile: Tile, id: PmTiles.Entry.TileId): Tile = new Tile(id, tile.length, tile.sha256, tile.part)

  final case class Plan(
      head: Vector[Byte],
      contents: Vector[Part],
      metadata: Vector[Byte],
      leaves: Vector[Byte],
      bytes: Basemap.LayerFetch.Bytes
  )

  def header(
      region: PmTilesExtract.Region,
      maximum: PmTiles.Zoom,
      kind: PmTiles.TileType,
      compression: PmTiles.Compression
  ): PmTiles.Header = PmTiles.Header(
    rootOffset = PmTiles.ByteOffset(0L),
    rootLength = PmTiles.ByteCount(0L),
    metadataOffset = PmTiles.ByteOffset(0L),
    metadataLength = PmTiles.ByteCount(0L),
    leafOffset = PmTiles.ByteOffset(0L),
    leafLength = PmTiles.ByteCount(0L),
    dataOffset = PmTiles.ByteOffset(0L),
    dataLength = PmTiles.ByteCount(0L),
    addressedTiles = PmTiles.Header.AddressedTiles(0L),
    tileEntries = PmTiles.Header.TileEntries(0L),
    tileContents = PmTiles.Header.TileContents(0L),
    clustered = PmTiles.Header.Clustered.Clustered,
    internalCompression = PmTiles.Compression.Gzip,
    tileCompression = compression,
    tileType = kind,
    minZoom = PmTiles.Zoom(0),
    maxZoom = maximum,
    minLon = region.west,
    minLat = region.south,
    maxLon = region.east,
    maxLat = region.north,
    centerZoom = PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(maximum).min(5)),
    centerLon =
      PmTiles.Header.E7.lifted((PmTiles.Header.E7.rawOf(region.west) + PmTiles.Header.E7.rawOf(region.east)) / 2.0),
    centerLat =
      PmTiles.Header.E7.lifted((PmTiles.Header.E7.rawOf(region.south) + PmTiles.Header.E7.rawOf(region.north)) / 2.0)
  )

  private def directories(entries: Vector[PmTiles.Entry]): (Vector[Byte], Vector[Byte]) =
    val direct = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    val capacity = PmTilesLayout.Bytes.long(PmTilesLayout.prefix) - PmTilesLayout.Bytes.long(PmTilesLayout.header)
    if direct.size.toLong <= capacity then direct -> Vector.empty
    else
      var pageSize = PmTilesLayout.Entries.int(PmTilesLayout.leaf)
      var root = Vector.empty[Byte]
      var leaves = Vector.empty[Byte]
      var fitted = false
      while !fitted do
        val pages = entries.grouped(pageSize).toVector
        val pointers = Vector.newBuilder[PmTiles.Entry]
        val payload = Vector.newBuilder[Byte]
        var offset = 0L
        pages.foreach { page =>
          val encoded = PmTiles.gzip(PmTiles.encodeDirectory(page))
          page.headOption.foreach { first =>
            pointers += PmTiles.Entry(
              tileId = first.tileId,
              offset = PmTiles.ByteOffset.lifted(offset),
              length = PmTiles.Entry.Length.lifted(encoded.size),
              runLength = PmTiles.Entry.RunLength(0)
            )
          }
          payload ++= encoded
          offset += encoded.size.toLong
        }
        root = PmTiles.gzip(PmTiles.encodeDirectory(pointers.result()))
        leaves = payload.result()
        fitted = root.size.toLong <= capacity
        if !fitted then pageSize *= 2
      root -> leaves

  def plan(template: PmTiles.Header, tiles: Vector[Tile], metadata: Json): Either[Basemap.Problem, Plan] =
    val compressedMetadata = PmTiles.gzip(writeToString(metadata).getBytes(StandardCharsets.UTF_8).toVector)
    val entries = ArrayBuffer.empty[PmTiles.Entry]
    val seen = HashMap.empty[(Tile.Sha256, PmTiles.Entry.Length), PmTiles.ByteOffset]
    val contents = Vector.newBuilder[Part]
    var dataBytes = 0L
    var previous = -1L
    var failure: Option[Basemap.Problem] = None
    tiles.foreach { tile =>
      val id = PmTiles.Entry.TileId.rawOf(tile.id)
      if id <= previous then
        failure = Some(
          Basemap.Problem.UnreadablePath(
            at = Basemap.Text("generated archive"),
            damage = Basemap.Text("generated tiles are not in strictly ascending order")
          )
        )
      previous = id
      val offset = seen.getOrElseUpdate(
        (tile.sha256, tile.length), {
          val position = PmTiles.ByteOffset.lifted(dataBytes)
          dataBytes += PmTiles.Entry.Length.rawOf(tile.length).toLong
          contents += tile.part
          position
        }
      )
      entries.lastOption match
        case Some(last)
            if last.offset == offset && last.length == tile.length &&
              PmTiles.Entry.TileId.rawOf(last.tileId) + PmTiles.Entry.RunLength.rawOf(last.runLength) == id =>
          entries(entries.size - 1) = last
            .modify(_.runLength)
            .setTo(
              PmTiles.Entry.RunLength.lifted(PmTiles.Entry.RunLength.rawOf(last.runLength).toInt + 1)
            )
        case _ =>
          val _ = entries.addOne(
            PmTiles.Entry(
              tileId = tile.id,
              offset = offset,
              length = tile.length,
              runLength = PmTiles.Entry.RunLength(1)
            )
          )
    }
    failure match
      case Some(problem) => Left(problem)
      case None          =>
        val (root, leaves) = directories(entries.toVector)
        val dataOffset = PmTilesLayout.Bytes.long(PmTilesLayout.prefix)
        val metadataOffset = dataOffset + dataBytes
        val leafOffset = metadataOffset + compressedMetadata.size.toLong
        val header = template
          .modify(_.rootOffset)
          .setTo(PmTiles.ByteOffset.lift.carried(PmTilesLayout.header))
          .modify(_.rootLength)
          .setTo(PmTiles.ByteCount.lifted(root.size.toLong))
          .modify(_.metadataOffset)
          .setTo(PmTiles.ByteOffset.lifted(metadataOffset))
          .modify(_.metadataLength)
          .setTo(PmTiles.ByteCount.lifted(compressedMetadata.size.toLong))
          .modify(_.leafOffset)
          .setTo(PmTiles.ByteOffset.lifted(leafOffset))
          .modify(_.leafLength)
          .setTo(PmTiles.ByteCount.lifted(leaves.size.toLong))
          .modify(_.dataOffset)
          .setTo(PmTiles.ByteOffset.lifted(dataOffset))
          .modify(_.dataLength)
          .setTo(PmTiles.ByteCount.lifted(dataBytes))
          .modify(_.addressedTiles)
          .setTo(PmTiles.Header.AddressedTiles.lifted(tiles.size.toLong))
          .modify(_.tileEntries)
          .setTo(PmTiles.Header.TileEntries.lifted(entries.size.toLong))
          .modify(_.tileContents)
          .setTo(PmTiles.Header.TileContents.lifted(seen.size.toLong))
          .modify(_.clustered)
          .setTo(PmTiles.Header.Clustered.Clustered)
          .modify(_.internalCompression)
          .setTo(PmTiles.Compression.Gzip)
        val beforePadding = PmTiles.encodeHeader(header) ++ root
        val padding = (dataOffset - beforePadding.size.toLong).toInt
        Right(
          Plan(
            head = beforePadding ++ Vector.fill(padding)(0.toByte),
            contents = contents.result(),
            metadata = compressedMetadata,
            leaves = leaves,
            bytes = Basemap.LayerFetch.Bytes.lifted(leafOffset + leaves.size.toLong)
          )
        )
