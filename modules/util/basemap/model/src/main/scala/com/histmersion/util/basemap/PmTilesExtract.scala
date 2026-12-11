package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import scala.collection.mutable.ArrayBuffer
import scala.math.{cos, floor, log, tan, toRadians, Pi}

private[basemap] object PmTilesExtract:
  final case class Chunk(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount)
  final case class Plan(
      header: PmTiles.Header,
      chunks: Vector[Chunk],
      contentBytes: PmTiles.ByteCount,
      entries: Vector[PmTiles.Entry]
  )
  final case class Region(
      west: PmTiles.Header.E7,
      south: PmTiles.Header.E7,
      east: PmTiles.Header.E7,
      north: PmTiles.Header.E7
  ):
    def bbox: Basemap.Status.Bbox = Basemap.Status.Bbox.lifted(
      s"${PmTiles.Header.E7.rawOf(west)},${PmTiles.Header.E7.rawOf(south)},${PmTiles.Header.E7.rawOf(east)},${PmTiles.Header.E7.rawOf(north)}"
    )

  final case class TileRange(
      west: PmTiles.TileColumn,
      east: PmTiles.TileColumn,
      north: PmTiles.TileRow,
      south: PmTiles.TileRow
  )

  def tileRange(bounds: Region, zoom: PmTiles.Zoom): TileRange =
    val side = 1L << PmTiles.Zoom.rawOf(zoom)
    def x(longitude: Double): PmTiles.TileColumn =
      PmTiles.TileColumn.lifted(floor((longitude + 180.0) / 360.0 * side.toDouble).toLong.max(0L).min(side - 1L))
    def y(latitude: Double): PmTiles.TileRow =
      val radians = toRadians(latitude.max(-85.05112878).min(85.05112878))
      PmTiles.TileRow.lifted(
        floor((1.0 - log(tan(radians) + 1.0 / cos(radians)) / Pi) / 2.0 * side.toDouble).toLong.max(0L).min(side - 1L)
      )
    TileRange(
      west = x(PmTiles.Header.E7.rawOf(bounds.west)),
      east = x(PmTiles.Header.E7.rawOf(bounds.east)),
      north = y(PmTiles.Header.E7.rawOf(bounds.north)),
      south = y(PmTiles.Header.E7.rawOf(bounds.south))
    )

  private def makeRegion(west: Double, south: Double, east: Double, north: Double): Region =
    Region(
      west = PmTiles.Header.E7.lifted(west),
      south = PmTiles.Header.E7.lifted(south),
      east = PmTiles.Header.E7.lifted(east),
      north = PmTiles.Header.E7.lifted(north)
    )

  def plan(
      index: PmTiles.Index,
      entries: Vector[PmTiles.Entry],
      bbox: Basemap.Status.Bbox,
      maximum: PmTiles.Zoom,
      largest: PmTiles.ByteCount,
      minimum: Option[PmTiles.Zoom] = None,
      overfetch: BasemapService.Overfetch = BasemapService.Overfetch(0.05)
  ): Either[Problems, Plan] =
    region(bbox).map { asked =>
      val bounds = makeRegion(
        west = PmTiles.Header.E7.rawOf(asked.west).max(PmTiles.Header.E7.rawOf(index.header.minLon)),
        south = PmTiles.Header.E7.rawOf(asked.south).max(PmTiles.Header.E7.rawOf(index.header.minLat)),
        east = PmTiles.Header.E7.rawOf(asked.east).min(PmTiles.Header.E7.rawOf(index.header.maxLon)),
        north = PmTiles.Header.E7.rawOf(asked.north).min(PmTiles.Header.E7.rawOf(index.header.maxLat))
      )
      val top = PmTiles.Zoom.rawOf(maximum).min(PmTiles.Zoom.rawOf(index.header.maxZoom)).min(26)
      val ceiling = PmTiles.Entry.TileId.rawOf(PmTiles.zoomBase(PmTiles.Zoom.lifted(top + 1)))
      val selected = entries
        .flatMap { entry =>
          val first = PmTiles.Entry.TileId.rawOf(entry.tileId)
          val until = (first + PmTiles.Entry.RunLength.rawOf(entry.runLength)).min(ceiling)
          val kept = Vector.newBuilder[PmTiles.Entry]
          var id = first
          while id < until do
            if id >= PmTiles.Entry.TileId
                .rawOf(PmTiles.zoomBase(minimum.getOrElse(index.header.minZoom))) && inside(id, bounds)
            then
              kept += entry
                .modify(_.tileId)
                .setTo(PmTiles.Entry.TileId.lifted(id))
                .modify(_.runLength)
                .setTo(PmTiles.Entry.RunLength.lifted(1))
            id += 1L
          kept.result()
        }
        .sortBy(entry => PmTiles.Entry.TileId.rawOf(entry.tileId))
      val contents = selected
        .map(entry => Chunk(entry.offset, PmTiles.ByteCount.lifted(PmTiles.Entry.Length.rawOf(entry.length).toLong)))
        .distinct
        .sortBy(chunk => PmTiles.ByteOffset.rawOf(chunk.offset))
      val chunks = coalesce(contents, largest, overfetch)
      val low = PmTiles.Zoom
        .rawOf(minimum.getOrElse(index.header.minZoom))
        .max(PmTiles.Zoom.rawOf(index.header.minZoom))
        .min(top)
      val header = index.header
        .modify(_.minZoom)
        .setTo(PmTiles.Zoom.lifted(low))
        .modify(_.maxZoom)
        .setTo(PmTiles.Zoom.lifted(top))
        .modify(_.minLon)
        .setTo(bounds.west)
        .modify(_.minLat)
        .setTo(bounds.south)
        .modify(_.maxLon)
        .setTo(bounds.east)
        .modify(_.maxLat)
        .setTo(bounds.north)
        .modify(_.centerZoom)
        .setTo(PmTiles.Zoom.lifted(low.max(top.min(5))))
        .modify(_.centerLon)
        .setTo(
          PmTiles.Header.E7.lifted(
            (PmTiles.Header.E7.rawOf(bounds.west) + PmTiles.Header.E7.rawOf(bounds.east)) / 2.0
          )
        )
        .modify(_.centerLat)
        .setTo(
          PmTiles.Header.E7.lifted(
            (PmTiles.Header.E7.rawOf(bounds.south) + PmTiles.Header.E7.rawOf(bounds.north)) / 2.0
          )
        )
      val payload = contents.iterator.map(chunk => PmTiles.ByteCount.rawOf(chunk.count)).sum
      Plan(header, chunks, PmTiles.ByteCount.lifted(payload), selected)
    }

  def coalesce(
      contents: Vector[Chunk],
      largest: PmTiles.ByteCount,
      overfetch: BasemapService.Overfetch
  ): Vector[Chunk] =
    val chunks = ArrayBuffer.empty[Chunk]
    contents.foreach { chunk =>
      val offset = PmTiles.ByteOffset.rawOf(chunk.offset)
      val length = PmTiles.ByteCount.rawOf(chunk.count)
      chunks.lastOption match
        case Some(previous) =>
          val start = PmTiles.ByteOffset.rawOf(previous.offset)
          val end = start + PmTiles.ByteCount.rawOf(previous.count)
          val gap = offset - end
          val allowed = (64L * 1024L).max((BasemapService.Overfetch.rawOf(overfetch) * (end - start).toDouble).toLong)
          if gap >= 0L && gap <= allowed && offset + length - start <= PmTiles.ByteCount.rawOf(largest) then
            chunks(chunks.size - 1) = previous.modify(_.count).setTo(PmTiles.ByteCount.lifted(offset + length - start))
          else
            val _ = chunks.addOne(chunk)
        case None =>
          val _ = chunks.addOne(chunk)
    }
    chunks.toVector

  enum Coverage derives CanEqual:
    case Inside, Outside

  def coverage(header: PmTiles.Header, zoom: PmTiles.Zoom, x: PmTiles.TileColumn, y: PmTiles.TileRow): Coverage =
    if inside(
        PmTiles.Entry.TileId.rawOf(PmTiles.tileId(zoom, x, y)),
        makeRegion(
          west = PmTiles.Header.E7.rawOf(header.minLon),
          south = PmTiles.Header.E7.rawOf(header.minLat),
          east = PmTiles.Header.E7.rawOf(header.maxLon),
          north = PmTiles.Header.E7.rawOf(header.maxLat)
        )
      )
    then Coverage.Inside
    else Coverage.Outside

  def validate(bbox: Basemap.Status.Bbox): Either[Problems, Basemap.Status.Bbox] = region(bbox).map(_ => bbox)

  def bounds(bbox: Basemap.Status.Bbox): Either[Problems, Region] = region(bbox)

  private def region(bbox: Basemap.Status.Bbox): Either[Problems, Region] =
    val raw = Basemap.Status.Bbox.rawOf(bbox).trim
    val parts = raw.split(',').toVector.flatMap(_.trim.toDoubleOption)
    if raw.equalsIgnoreCase("world") then Right(makeRegion(west = -180.0, south = -85.05, east = 180.0, north = 85.05))
    else
      parts match
        case Vector(west, south, east, north)
            if parts.forall(
              _.isFinite
            ) && west >= -180.0 && east <= 180.0 && south >= -90.0 && north <= 90.0 && west < east && south < north =>
          Right(makeRegion(west = west, south = south, east = east, north = north))
        case _ =>
          Left(
            NonEmptyVector.one(
              Basemap.Problem.UnreadablePath(
                at = Basemap.Text.lifted("bbox"),
                damage = Basemap.Text.lifted("expected world or west,south,east,north")
              )
            )
          )

  private def inside(id: Long, bounds: Region): Boolean =
    var zoom = 0
    while zoom < 26 && PmTiles.Entry.TileId.rawOf(PmTiles.zoomBase(PmTiles.Zoom.lifted(zoom + 1))) <= id do zoom += 1
    val side = 1L << zoom
    var distance = id - PmTiles.Entry.TileId.rawOf(PmTiles.zoomBase(PmTiles.Zoom.lifted(zoom)))
    var column = 0L
    var row = 0L
    var step = 1L
    while step < side do
      val rx = (distance / 2L) & 1L
      val ry = (distance ^ rx) & 1L
      if ry == 0L then
        if rx == 1L then
          column = step - 1L - column
          row = step - 1L - row
        val previous = column
        column = row
        row = previous
      column += step * rx
      row += step * ry
      distance /= 4L
      step *= 2L
    val range = tileRange(bounds, PmTiles.Zoom.lifted(zoom))
    column >= PmTiles.TileColumn.rawOf(range.west) && column <= PmTiles.TileColumn.rawOf(range.east) &&
    row >= PmTiles.TileRow.rawOf(range.north) && row <= PmTiles.TileRow.rawOf(range.south)
