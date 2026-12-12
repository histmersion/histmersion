package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{Event, PostgresEventRepository}
import domain.catalogue.maptiles.stored.{GridCellRow, SiteRow, TileCellRow}
import domain.catalogue.places.{Place, PlaceSql, SiteTypesSql}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

import java.util.Locale

final class TileRepo(events: PostgresEventRepository, sources: Event.Query.SourceFilter, media: Option[MapLayer])
    extends MapTileService.Repository:
  import TileRepo.*

  def availability(layer: MapTileService.Layer): MapTileService.Availability =
    if layer != MapTileService.Layer.Media || media.isDefined then MapTileService.Availability.Present
    else MapTileService.Availability.Missing

  def versions(using ReadTx): Either[Problems, Map[MapTileService.Group, MapTileService.Version]] =
    sql"SELECT grp, sum(weight)::bigint FROM map_changes GROUP BY grp ORDER BY grp COLLATE \"C\""
      .query[(String, MapTileService.Version)]
      .rows
      .flatMap { found =>
        val parsed = found.map { (name, version) =>
          MapTileService.Group.values
            .find(_.wire == name)
            .toRight(NonEmptyVector.one(MapTileService.Problem.UnknownGroup(TileFeatures.Text.lifted(name))))
            .map(_ -> version)
        }
        parsed.foldLeft[Either[Problems, Map[MapTileService.Group, MapTileService.Version]]](Right(Map.empty)) {
          (held, next) =>
            for old <- held; row <- next yield old + row
        }
      }

  def cut(query: MapTileService.Query, coordinate: TileCoord, settings: MapTileService.Settings)(using
      ReadTx
  ): Either[Problems, TileFeatures] =
    query.layer match
      case MapTileService.Layer.Media =>
        media
          .toRight(NonEmptyVector.one(MapTileService.Problem.LayerUnavailable(query.layer)))
          .flatMap(_.cut(query, coordinate, settings.grid))
      case MapTileService.Layer.Sites =>
        val candidates = sites(query, coordinate, settings)
        for
          cells <-
            if query.undated == MapTileService.Undated.Include then withUndated(query, coordinate, settings, candidates)
            else selected(candidates, coordinate, settings.grid)
          properties <- siteProperties(cells.filter(_.isItem).map(_.key))
        yield TileFeatures(
          cells.flatMap(cell =>
            if cell.isItem then properties.get(cell.key).map(cell.feature(coordinate.z, _))
            else Some(cell.feature(coordinate.z, Vector.empty))
          )
        )
      case MapTileService.Layer.Events =>
        for
          candidates <- events.tileCandidates(query.events, sources, envelope(coordinate), query.undated)
          cells <- selected(candidates, coordinate, settings.grid)
          records <- events.tileRecords(cells.filter(_.isItem).map(c => Event.Id.lift.carried(c.key)))
        yield
          val properties = records.map(g => TileCell.Key.lift.carried(g.event.id) -> TileCell.event(g).properties).toMap
          TileFeatures(
            cells.flatMap(cell =>
              if cell.isItem then properties.get(cell.key).map(cell.feature(coordinate.z, _))
              else Some(cell.feature(coordinate.z, Vector.empty))
            )
          )

  private def withUndated(query: MapTileService.Query, c: TileCoord, settings: MapTileService.Settings, dated: Frag)(
      using ReadTx
  ): Either[Problems, Vector[TileCell]] =
    for
      ds <- counted(dated, c, settings.grid)
      us <- UndatedSiteRepo.counted(query.siteType, c, settings)
      cells <-
        if GridCell.total(dated = ds, undated = us) <= settings.grid.pointsAt(c) then
          for
            items <- selected(dated, c, settings.grid, Some(Int.MaxValue))
            extras <- selected(
              UndatedSiteRepo.candidates(query.siteType, envelope(c), items.map(_.key)),
              c,
              settings.grid,
              Some(Int.MaxValue)
            )
          yield (items.map(cell => cell.withUndated(TileCell.Count(0))) ++ extras)
            .sortWith((a, b) => TileCell.Key.before(left = a.key, right = b.key))
        else Right(GridCell.merge(c.z, dated = ds, undated = us))
    yield cells

  def rebuild(settings: MapTileService.Settings)(using WriteTx): Either[Problems, Unit] =
    for
      _ <- UndatedSiteRepo.rebuild(settings)
      groups <- sql"SELECT grp FROM map_changes GROUP BY grp HAVING count(*) > 256 ORDER BY grp COLLATE \"C\""
        .query[String]
        .rows
      lock <- sql"SELECT pg_try_advisory_xact_lock(hashtext('histmersion.map_changes'))".query[Boolean].rows
    yield
      if lock.contains(true) then
        groups.foreach { group =>
          val _ =
            sql"WITH removed AS (DELETE FROM map_changes WHERE grp = $group RETURNING weight) INSERT INTO map_changes (grp, weight) SELECT $group, sum(weight) FROM removed HAVING count(*) > 0".update.written
        }

object TileRepo:
  private[maptiles] def envelope(c: TileCoord): Frag =
    val (west, bottom, east, top) = c.bounds
    val south = if TileCoord.Row.rawOf(c.y) == c.side - 1 then -90.0 else bottom
    val north = if TileCoord.Row.rawOf(c.y) == 0 then 90.0 else top
    sql"ST_MakeEnvelope($west, $south, $east, $north, 4326)"

  private[maptiles] def unitSquare: (Frag, Frag) =
    val max = TileCoord.maximumLatitude
    val min = -max
    val angle = sql"radians(greatest($min, least($max, lat)))"
    (
      sql"least(greatest((lon + 180) / 360.0, 0), 0.99999999999)",
      sql"least(greatest((1 - ln(tan($angle) + 1 / cos($angle)) / pi()) / 2, 0), 0.99999999999)"
    )

  private def placed(candidates: Frag, c: TileCoord, grid: TileGrid): Frag =
    val (mx, my) = unitSquare
    val side = c.side.toDouble
    val x = TileCoord.Column.rawOf(c.x)
    val y = TileCoord.Row.rawOf(c.y)
    val extent = TileGrid.Extent.rawOf(grid.extent)
    sql"WITH candidates AS MATERIALIZED ($candidates), placed AS MATERIALIZED (SELECT key, lon, lat, ub, CASE WHEN ps IS NOT NULL AND pe IS NOT NULL THEN (ps + pe) / 2.0 END AS mid, ($mx * $side - $x) * $extent AS px, ($my * $side - $y) * $extent AS py FROM candidates), visible AS MATERIALIZED (SELECT * FROM placed WHERE px >= 0 AND px < $extent AND py >= 0 AND py < $extent)"

  private[maptiles] def selected(candidates: Frag, c: TileCoord, grid: TileGrid, cap: Option[Int] = None)(using
      ReadTx
  ): Either[Problems, Vector[TileCell]] =
    val limit = cap.getOrElse(grid.pointsAt(c))
    val units = grid.units.max(1)
    val originX = TileCoord.Column.rawOf(c.x) * grid.perSide
    val originY = TileCoord.Row.rawOf(c.y) * grid.perSide
    val prefix = s"c${TileCoord.Zoom.rawOf(c.z)}/"
    sql"""${placed(candidates, c, grid)}, total AS (SELECT count(*) AS n FROM visible), squares AS (
      SELECT visible.*, floor(px / $units)::bigint AS gx, floor(py / $units)::bigint AS gy FROM visible), cells AS (
      SELECT key, floor(px)::int AS px, floor(py)::int AS py, 1 AS n, mid AS lo, mid AS hi, lon AS w, lat AS s, lon AS e, lat AS nn, CASE WHEN ub THEN 1 ELSE 0 END AS u, 0::bigint AS gx, 0::bigint AS gy
      FROM visible WHERE (SELECT n FROM total) <= $limit
      UNION ALL
      SELECT CASE WHEN count(*) = 1 THEN min(key COLLATE "C") ELSE $prefix || ($originX + gx) || '/' || ($originY + gy) END,
        floor(avg(px))::int, floor(avg(py))::int, count(*)::int, min(mid), max(mid), min(lon), min(lat), max(lon), max(lat), (count(*) FILTER (WHERE ub))::int,
        gx, gy
      FROM squares WHERE (SELECT n FROM total) > $limit GROUP BY gx, gy)
      SELECT key, px, py, n, lo, hi, w, s, e, nn, u FROM cells ORDER BY gx, gy, key COLLATE "C""""
      .query[TileCellRow.Tuple]
      .rows
      .map(_.map(t => TileCellRow.fromTuple(t).cell))

  private[maptiles] def counted(candidates: Frag, c: TileCoord, grid: TileGrid)(using
      ReadTx
  ): Either[Problems, Vector[GridCell]] =
    val units = grid.units.max(1)
    val originX = TileCoord.Column.rawOf(c.x) * grid.perSide
    val originY = TileCoord.Row.rawOf(c.y) * grid.perSide
    sql"""${placed(
        candidates,
        c,
        grid
      )} SELECT $originX + floor(px / $units)::bigint AS gx, $originY + floor(py / $units)::bigint AS gy,
      count(*)::int, (count(*) FILTER (WHERE ub))::int, sum(px), sum(py), coalesce(sum(px) FILTER (WHERE ub), 0), coalesce(sum(py) FILTER (WHERE ub), 0),
      min(mid), max(mid), min(lon), min(lat), max(lon), max(lat), min(key COLLATE "C") FROM visible GROUP BY 1, 2 ORDER BY gx, gy"""
      .query[GridCellRow.Tuple]
      .rows
      .map(_.map(t => GridCellRow.fromTuple(t).cell))

  private def sites(query: MapTileService.Query, c: TileCoord, settings: MapTileService.Settings): Frag =
    val marked = if query.undated == MapTileService.Undated.Include then
      sql"(lower_inf(p.period) AND upper_inf(p.period))"
    else sql"false"
    val typeClause = query.siteType
      .map(t => TileFeatures.Text.rawOf(t).trim.toLowerCase(Locale.ROOT))
      .filter(_.nonEmpty)
      .fold(sql"")(t => sql" AND ${SiteTypesSql.expr(sql"p")} = $t")
    sql"""SELECT p.id AS key, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, lower(p.period) AS ps, upper(p.period) - 1 AS pe,
      $marked AS ub FROM places p
      CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
      WHERE p.kind = ${Place.Kind("site")} AND p.geom IS NOT NULL AND ${PlaceSql.dated} AND p.geom && ${envelope(
        c
      )} AND ${PlaceSql.informative}
      AND ${PlaceSql.inWindow(
        from = query.events.filter.from,
        to = query.events.filter.to,
        modernFrom = settings.modernFrom
      )}$typeClause"""

  private def siteProperties(
      ids: Vector[TileCell.Key]
  )(using ReadTx): Either[Problems, Map[TileCell.Key, Vector[(TileFeatures.Key, TileFeatures.Value)]]] =
    if ids.isEmpty then Right(Map.empty)
    else
      sql"SELECT p.id, p.label, p.kind, ${SiteTypesSql.expr(sql"p")}, ${PlaceSql.basis}, lower(p.period), upper(p.period) - 1 FROM places p WHERE p.id = ANY($ids::text[]) ORDER BY p.id COLLATE \"C\""
        .query[SiteRow.Tuple]
        .rows
        .map(_.map(t => SiteRow.fromTuple(t)).map(row => row.id -> row.properties).toMap)
