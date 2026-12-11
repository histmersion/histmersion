package com.histmersion
package util.basemap

import hearth.kindlings.jsoniterjson.Json

import java.time.Instant

object NaturalEarthArchive:
  private def metadata(
      source: BasemapService.LayerSource,
      region: PmTilesExtract.Region,
      names: Int,
      fetched: Instant
  ): Json =
    val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))
    val version = url.split('/').find { segment =>
      val parts = segment.drop(1).split('.').toVector
      segment.startsWith("v") && (parts.size == 2 || parts.size == 3) && parts
        .forall(part => part.nonEmpty && part.forall(character => character >= '0' && character <= '9'))
    }
    val bbox =
      s"${PmTiles.Header.E7.rawOf(region.west)},${PmTiles.Header.E7.rawOf(region.south)},${PmTiles.Header.E7.rawOf(region.east)},${PmTiles.Header.E7.rawOf(region.north)}"
    Json.obj(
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

  def plan(
      source: BasemapService.LayerSource,
      region: PmTilesExtract.Region,
      labels: Vector[NaturalEarth.Label],
      tiles: Vector[NaturalEarthTiles.Tile],
      fetched: Instant
  ): Either[Basemap.Problem, GeneratedArchive.Plan] =
    GeneratedArchive.plan(
      template = GeneratedArchive.header(
        region = region,
        maximum = source.maximum.getOrElse(PmTiles.Zoom(0)),
        kind = PmTiles.TileType.Mvt,
        compression = PmTiles.Compression.Gzip
      ),
      tiles = tiles.map(tile => GeneratedArchive.Tile.inline(tile.id, tile.bytes)),
      metadata = metadata(source = source, region = region, names = labels.size, fetched = fetched)
    )
