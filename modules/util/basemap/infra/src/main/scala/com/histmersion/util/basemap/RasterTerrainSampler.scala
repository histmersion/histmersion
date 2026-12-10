package com.histmersion.util.basemap

import com.histmersion.kernel.boundary.raster.{Png, Raster, Terrarium, Webp}
import java.util.LinkedHashMap
import java.util.concurrent.locks.ReentrantLock
import scala.caps.SharedCapability

final class RasterTerrainSampler(limits: TerrainSampler.Limits) extends TerrainSampler, SharedCapability:
  private val gate = ReentrantLock()
  private val decoded = LinkedHashMap[RasterTerrainSampler.Source, Raster](16, 0.75f, true)
  private val rendered = LinkedHashMap[RasterTerrainSampler.Key, Basemap.TileAnswer.Found](16, 0.75f, true)

  def maximumDepth: TerrainSampler.Depth = limits.maximumDepth

  def descendant(
      parent: Basemap.TileAnswer.Found,
      depth: TerrainSampler.Depth,
      column: Basemap.Tile.Column,
      row: Basemap.Tile.Row
  ): Option[Basemap.TileAnswer.Found] =
    val levels = TerrainSampler.Depth.rawOf(depth)
    if levels < 1 || levels > 30 || levels > TerrainSampler.Depth.rawOf(maximumDepth) then None
    else
      val divisions = 1L << levels
      val x = PmTiles.TileColumn.rawOf(column)
      val y = PmTiles.TileRow.rawOf(row)
      if x < 0L || y < 0L || parent.bytes.size.toLong > TerrainSampler.Bytes.rawOf(limits.bytes).max(0L) then None
      else
        gate.lock()
        try
          val source = RasterTerrainSampler.Source(BasemapService.sha256(parent.bytes), parent.gzipEncoded)
          val key = RasterTerrainSampler.Key(source, depth = levels, column = x % divisions, row = y % divisions)
          Option(rendered.get(key)).orElse {
            val budget = Raster.Budget.lift.carried(limits.pixels)
            val image = Option(decoded.get(source)).orElse {
              unpack(parent).flatMap { bytes =>
                val parsed =
                  if Png.recognises(bytes) then Png.decode(bytes, budget)
                  else if Webp.recognises(bytes) then Webp.decode(bytes, budget)
                  else Left(Raster.Problem.Signature)
                parsed.toOption
                  .filter(value => Raster.Width.int(value.width) == Raster.Height.int(value.height))
                  .map { value =>
                    retain(decoded, source, value, TerrainSampler.Decoded.rawOf(limits.decoded))
                    value
                  }
              }
            }
            image.flatMap { value =>
              for
                descendant <- Terrarium.Descendant.from(depth = levels, column = x, row = y).toOption
                sampled <- Terrarium.resample(value, descendant, budget).toOption
              yield
                val found = Basemap.TileAnswer.Found(
                  Png.encode(sampled, Png.Compression(1)),
                  PmTiles.TileType.Png.mime,
                  Basemap.TileAnswer.GzipEncoded.lifted(raw = false)
                )
                retain(rendered, key, found, TerrainSampler.Rendered.rawOf(limits.rendered))
                found
            }
          }
        finally gate.unlock()

  private[basemap] def footprint: RasterTerrainSampler.Footprint =
    gate.lock()
    try RasterTerrainSampler.Footprint(decoded = decoded.size(), rendered = rendered.size())
    finally gate.unlock()

  private def unpack(parent: Basemap.TileAnswer.Found): Option[Vector[Byte]] =
    val largest = TerrainSampler.Bytes.rawOf(limits.bytes).max(0L).min(Int.MaxValue.toLong - 1L).toInt
    if parent.bytes.size > largest then None
    else if !Basemap.TileAnswer.GzipEncoded.rawOf(parent.gzipEncoded) then Some(parent.bytes)
    else PmTiles.gunzip(parent.bytes, PmTiles.ByteCount.lift.carried(limits.bytes)).toOption

  private def retain[K, V](cache: LinkedHashMap[K, V], key: K, value: V, maximum: Int): Unit =
    if maximum > 0 then
      val _ = cache.put(key, value)
      while cache.size() > maximum do
        val iterator = cache.keySet().iterator()
        val _ = cache.remove(iterator.next())

object RasterTerrainSampler:
  final private case class Source(digest: Basemap.Text, gzip: Basemap.TileAnswer.GzipEncoded)
  final private case class Key(source: Source, depth: Int, column: Long, row: Long)
  final private[basemap] case class Footprint(decoded: Int, rendered: Int)
