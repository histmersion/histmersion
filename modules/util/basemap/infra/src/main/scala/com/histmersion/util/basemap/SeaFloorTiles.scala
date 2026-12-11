package com.histmersion.util.basemap

import com.histmersion.util.http.Url
import com.histmersion.util.storage.Key
import hearth.kindlings.jsoniterjson.Json
import java.time.Instant

object SeaFloorTiles:
  final case class Tile(zoom: PmTiles.Zoom, column: PmTiles.TileColumn, row: PmTiles.TileRow):
    def id: PmTiles.Entry.TileId = PmTiles.tileId(zoom, column, row)
    def key: Key = Key.lift
      .parsed(
        Basemap.Text.lifted(
          s"${PmTiles.Zoom.rawOf(zoom)}-${PmTiles.TileColumn.rawOf(column)}-${PmTiles.TileRow.rawOf(row)}.png"
        )
      )
      .getOrElse(Key.Root)
    def missing: Key = Key.lift
      .parsed(
        Basemap.Text.lifted(
          s"${PmTiles.Zoom.rawOf(zoom)}-${PmTiles.TileColumn.rawOf(column)}-${PmTiles.TileRow.rawOf(row)}.none"
        )
      )
      .getOrElse(Key.Root)
    def url(template: Url): Url = Url.lift.carried(
      Basemap.Text.lifted(
        Basemap.Text
          .rawOf(Basemap.Text.lift.carried(template))
          .replace("{z}", PmTiles.Zoom.rawOf(zoom).toString)
          .replace("{x}", PmTiles.TileColumn.rawOf(column).toString)
          .replace("{y}", PmTiles.TileRow.rawOf(row).toString)
      )
    )

  def plan(
      region: PmTilesExtract.Region,
      maximum: PmTiles.Zoom,
      limit: BasemapService.Etopo.Tiles
  ): Either[Basemap.Problem, Vector[Tile]] =
    val top = PmTiles.Zoom.rawOf(maximum)
    val capacity = BasemapService.Etopo.Tiles.rawOf(limit).max(0).toLong
    val ranges = (0 to top.min(14)).map(zoom =>
      val z = PmTiles.Zoom.lifted(zoom)
      z -> PmTilesExtract.tileRange(region, z)
    )
    val count = ranges.map { (_, range) =>
      (PmTiles.TileColumn.rawOf(range.east) - PmTiles.TileColumn.rawOf(range.west) + 1L) *
        (PmTiles.TileRow.rawOf(range.south) - PmTiles.TileRow.rawOf(range.north) + 1L)
    }.sum
    if top < 0 || top > 14 || count > capacity then
      Left(
        Basemap.Problem
          .UnreadablePath(Basemap.Text("bathymetry"), Basemap.Text("bathymetry zoom or tile budget exceeded"))
      )
    else
      Right(
        ranges
          .flatMap { (zoom, range) =>
            for
              column <- PmTiles.TileColumn.rawOf(range.west) to PmTiles.TileColumn.rawOf(range.east)
              row <- PmTiles.TileRow.rawOf(range.north) to PmTiles.TileRow.rawOf(range.south)
            yield Tile(zoom, PmTiles.TileColumn.lifted(column), PmTiles.TileRow.lifted(row))
          }
          .toVector
          .sortBy(tile => PmTiles.Entry.TileId.rawOf(tile.id))
      )

  def metadata(
      source: BasemapService.LayerSource,
      region: PmTilesExtract.Region,
      fetched: Instant,
      origin: Url,
      build: Basemap.Text
  ): Json =
    Json.obj(
      "name" -> Json.fromString("histmersion sea floor"),
      "attribution" -> Json.fromString(Basemap.Text.rawOf(source.attribution)),
      "histmersion" -> Json.obj(
        "layer" -> Json.fromString(Basemap.Layer.Wire.rawOf(source.layer.wire)),
        "source" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(origin))),
        "build" -> Json.fromString(Basemap.Text.rawOf(build)),
        "bbox" -> Json.fromString(
          s"${PmTiles.Header.E7.rawOf(region.west)},${PmTiles.Header.E7.rawOf(region.south)},${PmTiles.Header.E7.rawOf(region.east)},${PmTiles.Header.E7.rawOf(region.north)}"
        ),
        "maxZoom" -> Json.fromInt(PmTiles.Zoom.rawOf(source.maximum.getOrElse(PmTiles.Zoom(0)))),
        "fetchedAt" -> Json.fromString(fetched.toString)
      )
    )
