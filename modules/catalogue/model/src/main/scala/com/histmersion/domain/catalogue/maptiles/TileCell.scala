package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.lang.Character

import scala.annotation.tailrec
import scala.math.floor

final case class TileCell(
    key: TileCell.Key,
    x: TileFeatures.X,
    y: TileFeatures.Y,
    count: TileCell.Count,
    low: Option[TileFeatures.Real],
    high: Option[TileFeatures.Real],
    west: Place.Lon,
    south: Place.Lat,
    east: Place.Lon,
    north: Place.Lat,
    undated: TileCell.Count
):
  private[catalogue] def isItem: Boolean = TileCell.Count.rawOf(count) == 1

  def shape: TileCell.Shape = if isItem then TileCell.Shape.Item else TileCell.Shape.Cluster

  private[catalogue] def withUndated(value: TileCell.Count): TileCell = this.modify(_.undated).setTo(value)

  def feature(
      zoom: TileCoord.Zoom,
      properties: Vector[(TileFeatures.Key, TileFeatures.Value)]
  ): TileFeatures.Point =
    import TileFeatures.{Key as K, Value, whole, real, text}
    val body =
      if isItem then properties
      else
        Vector(whole(K.Count, TileCell.Count.rawOf(count).toLong)) ++
          Option.when(TileCell.Count.rawOf(undated) > 0)(whole(K.Undated, TileCell.Count.rawOf(undated).toLong)) ++
          low.map(value => K.MidLo -> Value.Real(value)) ++ high.map(value => K.MidHi -> Value.Real(value)) ++
          Vector(
            real(K.West, Place.Lon.rawOf(west)),
            real(K.South, Place.Lat.rawOf(south)),
            real(K.East, Place.Lon.rawOf(east)),
            real(K.North, Place.Lat.rawOf(north))
          )
    val flag =
      Option.when(isItem && TileCell.Count.rawOf(undated) > 0)(whole(K.Undated, TileCell.Count.rawOf(undated).toLong))
    TileFeatures.Point(
      x,
      y,
      Vector(whole(K.Zoom, TileCoord.Zoom.rawOf(zoom).toLong), text(K.Key, TileCell.Key.rawOf(key))) ++ body ++ flag
    )

object TileCell:
  enum Shape derives CanEqual:
    case Item, Cluster

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Key = carry(raw)
    private[catalogue] def rawOf(value: Key): String = unwrap(value)
    private[catalogue] def before(left: Key, right: Key): Boolean =
      val a = unwrap(left)
      val b = unwrap(right)
      @tailrec def compare(i: Int, j: Int): Boolean =
        if i >= a.length then j < b.length
        else if j >= b.length then false
        else
          val x = a.codePointAt(i)
          val y = b.codePointAt(j)
          if x != y then x < y else compare(i = i + Character.charCount(x), j = j + Character.charCount(y))
      compare(i = 0, j = 0)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count): Int = unwrap(value)

  final case class Candidate(
      key: Key,
      lat: Place.Lat,
      lon: Place.Lon,
      middle: Option[TileFeatures.Real],
      undated: MapTileService.Undated,
      properties: Vector[(TileFeatures.Key, TileFeatures.Value)],
      projection: Option[Projection] = None
  )

  final case class Projection(x: TileFeatures.Real, y: TileFeatures.Real)

  private[catalogue] def site(
      p: Place,
      point: Place.Point,
      siteType: Option[String],
      undated: MapTileService.Undated,
      modern: Place.Properties.Modern
  ): Candidate =
    import TileFeatures.{Key as K, text, whole}
    Candidate(
      Key.lifted(Place.Id.rawOf(p.id)),
      point.lat,
      point.lon,
      (for lo <- p.period.start; hi <- p.period.end
      yield TileFeatures.Real.lifted((lo.rawValue.toDouble + hi.rawValue) / 2)),
      undated,
      Vector(
        text(K.Id, Place.Id.rawOf(p.id)),
        text(K.Label, Place.Label.rawOf(p.label)),
        text(K.Kind, Place.Kind.rawOf(p.kind))
      ) ++
        siteType.map(text(K.SiteType, _)) ++ Vector(
          text(
            K.Basis,
            if modern == Place.Properties.Modern.Present then "modern"
            else if p.period.start.isEmpty && p.period.end.isEmpty then "findings"
            else "dated"
          )
        ) ++
        p.period.start.map(y => whole(K.PeriodStart, y.rawValue)) ++ p.period.end.map(y =>
          whole(K.PeriodEnd, y.rawValue)
        )
    )

  private[catalogue] def event(g: Event.Geo): Candidate =
    import TileFeatures.{Key as K, text, whole}
    val e = g.event
    Candidate(
      Key.lifted(Event.Id.rawOf(e.id)),
      g.lat,
      g.lon,
      e.timeSpan.outer.map((lo, hi) => TileFeatures.Real.lifted((lo.rawValue.toDouble + hi.rawValue) / 2)),
      if e.timeSpan.outer.isEmpty then MapTileService.Undated.Include else MapTileService.Undated.Exclude,
      Vector(
        text(K.Id, Event.Id.rawOf(e.id)),
        text(K.Label, Event.Label.rawOf(e.label)),
        text(K.Kind, Event.Kind.rawOf(e.kind)),
        text(K.Scale, Event.Scale.rawOf(e.scale)),
        text(K.Historicity, Event.Historicity.rawOf(e.historicity))
      ) ++
        e.timeSpan.notBefore.map(y => whole(K.NotBefore, y.rawValue)) ++ e.timeSpan.beginBy.map(y =>
          whole(K.BeginBy, y.rawValue)
        ) ++
        e.timeSpan.endFrom.map(y => whole(K.EndFrom, y.rawValue)) ++ e.timeSpan.notAfter.map(y =>
          whole(K.NotAfter, y.rawValue)
        ) ++
        Vector(text(K.Anchor, Event.Geo.Anchor.rawOf(g.anchor))) ++ e.placeId.map(id =>
          text(K.PlaceId, Place.Id.rawOf(id))
        ) ++
        g.placeLabel.map(label => text(K.PlaceLabel, Place.Label.rawOf(label))) ++ e.parentId.map(id =>
          text(K.ParentId, Event.Id.rawOf(id))
        ) ++
        Vector(text(K.Tier, Event.Tier.rawOf(e.tier))) ++ g.size.map(size =>
          text(K.Size, Event.Geo.Size.rawOf(size))
        ) ++
        Vector(text(K.Precision, Event.Precision.rawOf(e.precision))) ++ g.dating.map(dating =>
          text(K.Dating, Event.Geo.Dating.rawOf(dating))
        )
    )

  private[catalogue] def placed(
      c: TileCoord,
      grid: TileGrid,
      candidates: Vector[Candidate]
  ): Vector[(Candidate, Double, Double)] =
    candidates.sortWith((a, b) => Key.before(left = a.key, right = b.key)).flatMap { item =>
      val (x, y) = item.projection.fold(c.units(item.lat, item.lon, grid.extent))(c.units(_, grid.extent))
      Option.when(x >= 0 && y >= 0 && x < TileGrid.Extent.rawOf(grid.extent) && y < TileGrid.Extent.rawOf(grid.extent))(
        (item, x, y)
      )
    }

  private[catalogue] def counted(c: TileCoord, grid: TileGrid, candidates: Vector[Candidate]): Vector[GridCell] =
    val originX = TileCoord.Column.rawOf(c.x) * grid.perSide
    val originY = TileCoord.Row.rawOf(c.y) * grid.perSide
    placed(c, grid, candidates)
      .groupBy((_, x, y) => (floor(x / grid.units).toLong, floor(y / grid.units).toLong))
      .toVector
      .sortBy(_._1)
      .collect { case ((gx, gy), first +: rest) =>
        val found = first +: rest
        val duplicates = found.filter(_._1.undated == MapTileService.Undated.Include)
        val mids = found.flatMap(_._1.middle)
        GridCell(
          column = GridCell.Index.lifted(originX + gx),
          row = GridCell.Index.lifted(originY + gy),
          count = Count.lifted(found.size),
          duplicates = Count.lifted(duplicates.size),
          x = GridCell.Sum.lifted(found.map(_._2).sum),
          y = GridCell.Sum.lifted(found.map(_._3).sum),
          duplicateX = GridCell.Sum.lifted(duplicates.map(_._2).sum),
          duplicateY = GridCell.Sum.lifted(duplicates.map(_._3).sum),
          low = mids.minOption,
          high = mids.maxOption,
          west = found.map(_._1.lon).min,
          south = found.map(_._1.lat).min,
          east = found.map(_._1.lon).max,
          north = found.map(_._1.lat).max,
          one = first._1.key
        )
      }

  def cells(c: TileCoord, grid: TileGrid, candidates: Vector[Candidate]): TileFeatures =
    TileFeatures(selected(c, grid, candidates).map(entry => entry._1.feature(c.z, entry._2)))

  def selected(
      c: TileCoord,
      grid: TileGrid,
      candidates: Vector[Candidate],
      cap: Option[Int] = None
  ): Vector[(TileCell, Vector[(TileFeatures.Key, TileFeatures.Value)])] =
    val items = placed(c, grid, candidates)
    val cells =
      if items.size <= cap.getOrElse(grid.pointsAt(c)) then
        items.map { (item, x, y) =>
          val cell = TileCell(
            item.key,
            TileFeatures.X.lifted(floor(x).toInt),
            TileFeatures.Y.lifted(floor(y).toInt),
            count = Count(1),
            low = item.middle,
            high = item.middle,
            west = item.lon,
            south = item.lat,
            east = item.lon,
            north = item.lat,
            undated = Count.lifted(if item.undated == MapTileService.Undated.Include then 1 else 0)
          )
          cell -> item.properties
        }
      else
        val grouped: Vector[((Long, Long), Vector[(Candidate, Double, Double)])] = items
          .groupBy((_, x, y) => (floor(x / grid.units).toLong, floor(y / grid.units).toLong))
          .toVector
          .sortBy(_._1)
        grouped.collect { case ((gx, gy), first +: rest) =>
          val found: Vector[(Candidate, Double, Double)] = first +: rest
          val n = found.size
          val mids = found.flatMap(_._1.middle).map(TileFeatures.Real.rawOf)
          val key = if n == 1 then first._1.key
          else
            Key.lifted(
              s"c${TileCoord.Zoom.rawOf(c.z)}/${TileCoord.Column.rawOf(c.x) * grid.perSide + gx}/${TileCoord.Row.rawOf(c.y) * grid.perSide + gy}"
            )
          val cell = TileCell(
            key,
            TileFeatures.X.lifted(floor(found.map(_._2).sum / n).toInt),
            TileFeatures.Y.lifted(floor(found.map(_._3).sum / n).toInt),
            count = Count.lifted(n),
            low = mids.minOption.map(TileFeatures.Real.lifted),
            high = mids.maxOption.map(TileFeatures.Real.lifted),
            west = found.map(_._1.lon).min,
            south = found.map(_._1.lat).min,
            east = found.map(_._1.lon).max,
            north = found.map(_._1.lat).max,
            undated = Count.lifted(found.count(_._1.undated == MapTileService.Undated.Include))
          )
          cell -> (if n == 1 then first._1.properties else Vector.empty)
        }
    cells
