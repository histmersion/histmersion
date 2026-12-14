package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.maptiles.stored.SiteTileRow
import domain.catalogue.places.{PlaceSql, SiteTypesSql}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final private[maptiles] class SiteTileRepo(tiles: TileCache):
  private val cache = AtomicReference(Option.empty[SiteTileRepo.Snapshot])
  private val loading = ReentrantLock()

  def current(versions: Map[MapTileService.Group, MapTileService.Version], settings: MapTileService.Settings)(using
      ReadTx
  ): Either[Problems, SiteTileRepo.Snapshot] =
    loading.lock()
    try
      val relevant = versions.filter((group, _) => MapTileService.Layer.Sites.groups.contains(group))
      cache.get().filter(_.versions.get(MapTileService.Group.Places) == relevant.get(MapTileService.Group.Places)) match
        case Some(snapshot) => Right(snapshot)
        case None           =>
          val (mx, my) = TileRepo.unitSquare
          sql"""WITH source AS MATERIALIZED (
            SELECT p.id, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, p.period::text AS period,
              coalesce((p.properties->>'modern')::boolean, false)::text AS modern, ${SiteTypesSql.expr(sql"p")} AS site_type,
              CASE WHEN lower(p.period) IS NOT NULL AND upper(p.period) IS NOT NULL THEN (lower(p.period) + (upper(p.period) - 1)) / 2.0 END::float8 AS mid,
              lower_inf(p.period) AND upper_inf(p.period) AS undated,
              ${PlaceSql.inWindow(from = None, to = None, modernFrom = settings.modernFrom)} AS included
            FROM places p CROSS JOIN LATERAL
            (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
            WHERE ${PlaceSql.site} AND p.geom IS NOT NULL AND NOT ST_IsEmpty(p.geom) AND ${PlaceSql.dated} AND ${PlaceSql.informative})
            SELECT id, lon, lat, period, modern, site_type, mid, undated, included, $mx, $my FROM source ORDER BY id COLLATE "C" """
            .query[SiteTileRow.Tuple]
            .rows
            .map { tuples =>
              val rows = tuples.map { tuple =>
                val row = SiteTileRow.fromTuple(tuple)
                row -> row.candidate
              }
              val flags = rows.map((row, _) => if row.included then 1.toByte else 0.toByte)
              val snapshot = SiteTileRepo.Snapshot(relevant, rows, flags)
              cache.set(Some(snapshot))
              snapshot
            }
    finally loading.unlock()

  def candidates(
      snapshot: SiteTileRepo.Snapshot,
      query: MapTileService.Query,
      coordinate: TileCoord,
      settings: MapTileService.Settings,
      versions: Map[MapTileService.Group, MapTileService.Version]
  )(using ReadTx): Either[Problems, Vector[TileCell.Candidate]] =
    loading.lock()
    try
      val key = SiteTileRepo.key(query, settings, versions)
      val flags = tiles.get(key) match
        case Some(held) => Right(held)
        case None       =>
          val relevant = versions.filter((group, _) => MapTileService.Layer.Sites.groups.contains(group))
          val selected =
            if query.events.filter.from.isEmpty && query.events.filter.to.isEmpty && snapshot.versions == relevant then
              Right(snapshot.included)
            else
              val ids = snapshot.rows.map(_._1.id)
              val periods = snapshot.rows.map(_._1.period)
              val modern = snapshot.rows.map(_._1.modern)
              sql"""SELECT p.id FROM unnest($ids::text[], $periods::text[], $modern::text[]) raw(id, period, modern)
              CROSS JOIN LATERAL (SELECT raw.id, raw.period::int8range AS period, raw.modern::boolean AS modern OFFSET 0) p
              WHERE ${PlaceSql.inWindow(
                  from = query.events.filter.from,
                  to = query.events.filter.to,
                  modernFrom = settings.modernFrom,
                  modern = sql"p.modern"
                )}
              ORDER BY p.id COLLATE "C" """.query[TileCell.Key].rows.map { keys =>
                val held = keys.toSet
                snapshot.rows.map((row, _) => if held(row.id) then 1.toByte else 0.toByte)
              }
          selected.map { mask =>
            tiles.put(key, mask, settings.cacheBytes)
            mask
          }
      flags.map(mask => snapshot.candidates(query, coordinate, mask))
    finally loading.unlock()

private[maptiles] object SiteTileRepo:
  def key(
      query: MapTileService.Query,
      settings: MapTileService.Settings,
      versions: Map[MapTileService.Group, MapTileService.Version]
  ): MapTileService.CacheKey =
    val from = query.events.filter.from.fold("*")(_.rawValue.toString)
    val to = query.events.filter.to.fold("*")(_.rawValue.toString)
    val generations = MapTileService.Layer.Sites.groups.map(group =>
      MapTileService.Version.rawOf(versions.getOrElse(group, MapTileService.Version(0L))).toString
    )
    MapTileService.CacheKey.lifted(
      (Vector("sites-selection", from, to, settings.modernFrom.rawValue.toString) ++ generations).mkString("|")
    )

  final case class Snapshot(
      versions: Map[MapTileService.Group, MapTileService.Version],
      rows: Vector[(SiteTileRow, TileCell.Candidate)],
      included: Vector[Byte]
  ):
    def candidates(query: MapTileService.Query, c: TileCoord, mask: Vector[Byte]): Vector[TileCell.Candidate] =
      val wanted = query.siteType
        .map(t => TileFeatures.Text.rawOf(t).trim.toLowerCase(Locale.ROOT))
        .filter(_.nonEmpty)
        .map(TileFeatures.Text.lifted)
      val selected = Vector.newBuilder[TileCell.Candidate]
      rows.indices.foreach { index =>
        val (row, candidate) = rows(index)
        if mask(index) != 0 && row.within(c) && wanted.forall(row.siteType.contains) then
          val marked =
            if query.undated == MapTileService.Undated.Exclude && candidate.undated == MapTileService.Undated.Include
            then candidate.modify(_.undated).setTo(MapTileService.Undated.Exclude)
            else candidate
          val _ = selected.addOne(marked)
      }
      selected.result()
