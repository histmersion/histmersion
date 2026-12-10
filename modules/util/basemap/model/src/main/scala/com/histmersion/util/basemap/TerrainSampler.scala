package com.histmersion.util.basemap

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

trait TerrainSampler extends SharedCapability:
  def maximumDepth: TerrainSampler.Depth
  def descendant(
      parent: Basemap.TileAnswer.Found,
      depth: TerrainSampler.Depth,
      column: Basemap.Tile.Column,
      row: Basemap.Tile.Row
  ): Option[Basemap.TileAnswer.Found]

object TerrainSampler:
  final case class Limits(bytes: Bytes, pixels: Pixels, decoded: Decoded, rendered: Rendered, maximumDepth: Depth)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[basemap] def rawOf(value: Bytes): Long = unwrap(value)

  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Pure]

  type Decoded = Decoded.T
  object Decoded extends Newtype[Int, Pure]:
    private[basemap] def rawOf(value: Decoded): Int = unwrap(value)

  type Rendered = Rendered.T
  object Rendered extends Newtype[Int, Pure]:
    private[basemap] def rawOf(value: Rendered): Int = unwrap(value)

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]:
    private[basemap] def rawOf(value: Depth): Int = unwrap(value)
    private[basemap] def between(child: Basemap.Zoom, parent: Basemap.Zoom): Depth =
      carry(PmTiles.Zoom.rawOf(child) - PmTiles.Zoom.rawOf(parent))
