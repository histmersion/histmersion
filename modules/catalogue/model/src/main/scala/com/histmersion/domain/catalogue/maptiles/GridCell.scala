package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.floor

final case class GridCell(
    column: GridCell.Index,
    row: GridCell.Index,
    count: TileCell.Count,
    duplicates: TileCell.Count,
    x: GridCell.Sum,
    y: GridCell.Sum,
    duplicateX: GridCell.Sum,
    duplicateY: GridCell.Sum,
    low: Option[TileFeatures.Real],
    high: Option[TileFeatures.Real],
    west: Place.Lon,
    south: Place.Lat,
    east: Place.Lon,
    north: Place.Lat,
    one: TileCell.Key
)

object GridCell:
  type Index = Index.T
  object Index extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Index = carry(raw)
    private[catalogue] def rawOf(value: Index): Long = unwrap(value)

  type Sum = Sum.T
  object Sum extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): Sum = carry(raw)
    private[catalogue] def rawOf(value: Sum): Double = unwrap(value)

  private[catalogue] def total(dated: Vector[GridCell], undated: Vector[GridCell]): Long =
    dated.map(c => TileCell.Count.rawOf(c.count).toLong - TileCell.Count.rawOf(c.duplicates)).sum +
      undated.map(c => TileCell.Count.rawOf(c.count).toLong).sum

  def merge(zoom: TileCoord.Zoom, dated: Vector[GridCell], undated: Vector[GridCell]): Vector[TileCell] =
    val ds = dated.map(c => (c.column, c.row) -> c).toMap
    val us = undated.map(c => (c.column, c.row) -> c).toMap
    (ds.keySet ++ us.keySet).toVector.sorted.flatMap { index =>
      val d = ds.get(index)
      val u = us.get(index)
      val both = d.toVector ++ u
      val duplicates = d.fold(0)(c => TileCell.Count.rawOf(c.duplicates))
      val extra = (u.fold(0)(c => TileCell.Count.rawOf(c.count)) - duplicates).max(0)
      val n = d.fold(0)(c => TileCell.Count.rawOf(c.count)) + extra
      d.orElse(u).filter(_ => n > 0).map { first =>
        val sx =
          both.map(c => Sum.rawOf(c.x)).sum - (if u.isDefined then d.fold(0.0)(c => Sum.rawOf(c.duplicateX)) else 0.0)
        val sy =
          both.map(c => Sum.rawOf(c.y)).sum - (if u.isDefined then d.fold(0.0)(c => Sum.rawOf(c.duplicateY)) else 0.0)
        val key = if n > 1 then
          TileCell.Key.lifted(s"c${TileCoord.Zoom.rawOf(zoom)}/${Index.rawOf(index._1)}/${Index.rawOf(index._2)}")
        else (if extra == 0 then d else u).getOrElse(first).one
        TileCell(
          key,
          TileFeatures.X.lifted(floor(sx / n).toInt),
          TileFeatures.Y.lifted(floor(sy / n).toInt),
          count = TileCell.Count.lifted(n),
          low = d.flatMap(_.low),
          high = d.flatMap(_.high),
          west = both.map(_.west).min,
          south = both.map(_.south).min,
          east = both.map(_.east).max,
          north = both.map(_.north).max,
          undated = TileCell.Count.lifted(extra)
        )
      }
    }
