package com.histmersion.util.basemap

import com.histmersion.kernel.boundary.raster.PmTilesLayout
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import java.nio.charset.StandardCharsets
import java.time.Instant
import scala.collection.mutable.{ArrayBuffer, HashMap}

object NaturalEarthArchive:
  final case class Plan(
      head: Vector[Byte],
      contents: Vector[Vector[Byte]],
      metadata: Vector[Byte],
      leaves: Vector[Byte],
      bytes: Basemap.LayerFetch.Bytes
  )

  private def metadata(
      source: BasemapService.LayerSource,
      region: PmTilesExtract.Region,
      names: Int,
      fetched: Instant
  ): Vector[Byte] =
    val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))
    val version = url.split('/').find { segment =>
      val parts = segment.drop(1).split('.').toVector
      segment.startsWith("v") && (parts.size == 2 || parts.size == 3) && parts
        .forall(part => part.nonEmpty && part.forall(character => character >= '0' && character <= '9'))
    }
    val bbox =
      s"${PmTiles.Header.E7.rawOf(region.west)},${PmTiles.Header.E7.rawOf(region.south)},${PmTiles.Header.E7.rawOf(region.east)},${PmTiles.Header.E7.rawOf(region.north)}"
    val document = Json.obj(
      "name" -> Json.fromString("histmersion physical names"),
      "vector_layers" -> Json
        .arr(Json.obj("id" -> Json.fromString("physical")), Json.obj("id" -> Json.fromString("rivers"))),
      "attribution" -> Json.fromString(Basemap.Text.rawOf(source.attribution)),
      "histmersion" -> Json.obj(
        "layer" -> Json.fromString(Basemap.Layer.Wire.rawOf(source.layer.wire)),
        "source" -> Json.fromString(url),
        "build" -> Json.fromString(version.fold("Natural Earth")(value => "Natural Earth " + value)),
        "bbox" -> Json.fromString(bbox),
        "maxZoom" -> Json.fromInt(PmTiles.Zoom.rawOf(source.maximum.getOrElse(PmTiles.Zoom(0)))),
        "names" -> Json.fromInt(names),
        "fetchedAt" -> Json.fromString(fetched.toString)
      )
    )
    PmTiles.gzip(writeToString(document).getBytes(StandardCharsets.UTF_8).toVector)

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

  def plan(
      source: BasemapService.LayerSource,
      region: PmTilesExtract.Region,
      labels: Vector[NaturalEarth.Label],
      tiles: Vector[NaturalEarthTiles.Tile],
      fetched: Instant
  ): Either[Basemap.Problem, Plan] =
    val entries = ArrayBuffer.empty[PmTiles.Entry]
    val seen = HashMap.empty[Vector[Byte], (PmTiles.ByteOffset, PmTiles.Entry.Length)]
    val contents = Vector.newBuilder[Vector[Byte]]
    var dataBytes = 0L
    var previous = -1L
    var failure: Option[Basemap.Problem] = None
    tiles.foreach { tile =>
      val id = PmTiles.Entry.TileId.rawOf(tile.id)
      if id <= previous then
        failure = Some(
          Basemap.Problem.UnreadablePath(
            at = Basemap.Text("labels"),
            damage = Basemap.Text("generated tiles are not in strictly ascending order")
          )
        )
      previous = id
      val (offset, length) = seen.getOrElseUpdate(
        tile.bytes, {
          val position = PmTiles.ByteOffset.lifted(dataBytes)
          dataBytes += tile.bytes.size.toLong
          contents += tile.bytes
          position -> PmTiles.Entry.Length.lifted(tile.bytes.size)
        }
      )
      entries.lastOption match
        case Some(last)
            if last.offset == offset && last.length == length &&
              PmTiles.Entry.TileId.rawOf(last.tileId) + PmTiles.Entry.RunLength.rawOf(last.runLength).toLong == id =>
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
              length = length,
              runLength = PmTiles.Entry.RunLength(1)
            )
          )
    }
    failure match
      case Some(problem) => Left(problem)
      case None          =>
        val (root, leaves) = directories(entries.toVector)
        val meta = metadata(source = source, region = region, names = labels.size, fetched = fetched)
        val dataOffset = PmTilesLayout.Bytes.long(PmTilesLayout.prefix)
        val metadataOffset = dataOffset + dataBytes
        val leafOffset = metadataOffset + meta.size.toLong
        val maximum = source.maximum.getOrElse(PmTiles.Zoom(0))
        val header = PmTiles.Header(
          rootOffset = PmTiles.ByteOffset.lift.carried(PmTilesLayout.header),
          rootLength = PmTiles.ByteCount.lifted(root.size.toLong),
          metadataOffset = PmTiles.ByteOffset.lifted(metadataOffset),
          metadataLength = PmTiles.ByteCount.lifted(meta.size.toLong),
          leafOffset = PmTiles.ByteOffset.lifted(leafOffset),
          leafLength = PmTiles.ByteCount.lifted(leaves.size.toLong),
          dataOffset = PmTiles.ByteOffset.lifted(dataOffset),
          dataLength = PmTiles.ByteCount.lifted(dataBytes),
          addressedTiles = PmTiles.Header.AddressedTiles.lifted(tiles.size.toLong),
          tileEntries = PmTiles.Header.TileEntries.lifted(entries.size.toLong),
          tileContents = PmTiles.Header.TileContents.lifted(seen.size.toLong),
          clustered = PmTiles.Header.Clustered.Clustered,
          internalCompression = PmTiles.Compression.Gzip,
          tileCompression = PmTiles.Compression.Gzip,
          tileType = PmTiles.TileType.Mvt,
          minZoom = PmTiles.Zoom(0),
          maxZoom = maximum,
          minLon = region.west,
          minLat = region.south,
          maxLon = region.east,
          maxLat = region.north,
          centerZoom = PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(maximum).min(5)),
          centerLon = PmTiles.Header.E7
            .lifted((PmTiles.Header.E7.rawOf(region.west) + PmTiles.Header.E7.rawOf(region.east)) / 2.0),
          centerLat = PmTiles.Header.E7.lifted(
            (PmTiles.Header.E7.rawOf(region.south) + PmTiles.Header.E7.rawOf(region.north)) / 2.0
          )
        )
        val beforePadding = PmTiles.encodeHeader(header) ++ root
        val padding = (dataOffset - beforePadding.size.toLong).toInt
        Right(
          Plan(
            head = beforePadding ++ Vector.fill(padding)(0.toByte),
            contents = contents.result(),
            metadata = meta,
            leaves = leaves,
            bytes = Basemap.LayerFetch.Bytes.lifted(leafOffset + leaves.size.toLong)
          )
        )
