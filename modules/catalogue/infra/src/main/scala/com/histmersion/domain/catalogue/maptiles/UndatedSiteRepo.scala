package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.maptiles.stored.GridCellRow
import domain.catalogue.places.{Place, PlaceSql, SiteTypesSql}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}

import java.util.Locale

private[maptiles] object UndatedSiteRepo:
  private def undated: Frag =
    sql"p.kind = ${Place.Kind("site")} AND p.geom IS NOT NULL AND lower_inf(p.period) AND upper_inf(p.period)"

  private def typed(siteType: Option[TileFeatures.Text]): Frag =
    siteType
      .map(t => TileFeatures.Text.rawOf(t).trim.toLowerCase(Locale.ROOT))
      .filter(_.nonEmpty)
      .fold(sql"")(t => sql" AND ${SiteTypesSql.expr(sql"p")} = $t")

  def candidates(siteType: Option[TileFeatures.Text], envelope: Frag, except: Vector[TileCell.Key]): Frag =
    val omit = if except.isEmpty then sql"" else sql" AND NOT (p.id = ANY($except::text[]))"
    sql"""SELECT p.id AS key, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, NULL::bigint AS ps, NULL::bigint AS pe, true AS ub
      FROM places p CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
      WHERE $undated AND p.geom && $envelope AND ${PlaceSql.informative}${typed(siteType)}$omit"""

  def counted(siteType: Option[TileFeatures.Text], c: TileCoord, settings: MapTileService.Settings)(using
      ReadTx
  ): Either[Problems, Vector[GridCell]] =
    val perSide = settings.grid.perSide
    val wanted = settings.keptZoom
    for
      version <- currentVersion
      built <- sql"SELECT version, per_side, max_zoom::int FROM site_undated_build ORDER BY id"
        .query[(MapTileService.Version, Int, TileCoord.Zoom)]
        .rows
      fresh = built.exists((v, p, z) => v == version && p == perSide && Ordering[TileCoord.Zoom].gteq(z, wanted))
      cells <-
        if fresh && Ordering[TileCoord.Zoom].lteq(c.z, wanted) then kept(siteType, c, settings.grid)
        else TileRepo.counted(candidates(siteType, TileRepo.envelope(c), Vector.empty), c, settings.grid)
    yield cells

  private def currentVersion(using ReadTx): Either[Problems, MapTileService.Version] =
    val group = MapTileService.Group.Undated.wire
    sql"SELECT coalesce(sum(weight), 0)::bigint FROM map_changes WHERE grp = $group"
      .query[MapTileService.Version]
      .rows
      .map(_.headOption.getOrElse(MapTileService.Version(0L)))

  private def kept(siteType: Option[TileFeatures.Text], c: TileCoord, grid: TileGrid)(using
      ReadTx
  ): Either[Problems, Vector[GridCell]] =
    val x = TileCoord.Column.rawOf(c.x)
    val y = TileCoord.Row.rawOf(c.y)
    val side = c.side.toDouble
    val extent = TileGrid.Extent.rawOf(grid.extent)
    val perSide = grid.perSide
    val gx = x * perSide
    val gy = y * perSide
    val east = gx + perSide
    val south = gy + perSide
    val typed = siteType
      .map(t => TileFeatures.Text.rawOf(t).trim.toLowerCase(Locale.ROOT))
      .filter(_.nonEmpty)
      .fold(sql"")(t => sql" AND site_type = $t")
    sql"""SELECT gx, gy, sum(n)::int, 0, (sum(sx) * $side - sum(n) * $x) * $extent, (sum(sy) * $side - sum(n) * $y) * $extent,
      0::float8, 0::float8, NULL::float8, NULL::float8, min(w), min(s), max(e), max(nn), min(one COLLATE "C")
      FROM site_undated_cells WHERE z = ${c.z} AND gx >= $gx AND gx < $east AND gy >= $gy AND gy < $south$typed GROUP BY gx, gy ORDER BY gx, gy"""
      .query[GridCellRow.Tuple]
      .rows
      .map(_.map(t => GridCellRow.fromTuple(t).cell))

  def rebuild(settings: MapTileService.Settings)(using WriteTx): Either[Problems, Unit] =
    for
      locked <- sql"SELECT pg_try_advisory_xact_lock(hashtext('histmersion.site_undated_cells'))".query[Boolean].rows
      version <- currentVersion
      built <- sql"SELECT version, per_side, max_zoom::int FROM site_undated_build ORDER BY id"
        .query[(MapTileService.Version, Int, TileCoord.Zoom)]
        .rows
    yield
      val fresh = built.exists { (v, p, z) =>
        v == version && p == settings.grid.perSide && Ordering[TileCoord.Zoom].gteq(z, settings.keptZoom)
      }
      if locked.contains(true) && !fresh then
        val perSide = settings.grid.perSide
        val zoom = settings.keptZoom
        val (mx, my) = TileRepo.unitSquare
        val _ = sql"DELETE FROM site_undated_cells".update.written
        val _ = sql"""INSERT INTO site_undated_cells (z, gx, gy, site_type, n, sx, sy, w, s, e, nn, one)
          SELECT z, floor(mx * ((1::bigint << z) * $perSide))::bigint, floor(my * ((1::bigint << z) * $perSide))::bigint,
            site_type, count(*)::int, sum(mx), sum(my), min(lon), min(lat), max(lon), max(lat), min(id COLLATE "C")
          FROM (SELECT id, lon, lat, site_type, $mx AS mx, $my AS my FROM (
            SELECT p.id, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, coalesce(${SiteTypesSql.expr(sql"p")}, '') AS site_type
            FROM places p CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
            WHERE $undated AND ${PlaceSql.informative}) source) projected
          CROSS JOIN generate_series(0, $zoom) zoom(z) GROUP BY 1, 2, 3, 4""".update.written
        val _ =
          sql"""INSERT INTO site_undated_build (id, version, per_side, max_zoom) VALUES (true, $version, $perSide, $zoom)
          ON CONFLICT (id) DO UPDATE SET version = EXCLUDED.version, per_side = EXCLUDED.per_side, max_zoom = EXCLUDED.max_zoom, built_at = now()""".update.written
