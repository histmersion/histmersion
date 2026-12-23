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
  private val held = AtomicReference(Option.empty[SiteTileRepo.Snapshot])
  private val loading = ReentrantLock()

  def current(versions: Map[MapTileService.Group, MapTileService.Version])(using
      ReadTx
  ): Either[Problems, SiteTileRepo.Snapshot] =
    val relevant = SiteTileRepo.relevant(versions)
    held.get() match
      case None                                                                            => refresh(versions)
      case Some(snapshot) if snapshot.versions == relevant || !snapshot.sameRows(relevant) => Right(snapshot)
      case Some(snapshot)                                                                  =>
        if loading.tryLock() then
          try
            SiteTileRepo.evidence(snapshot.rows).map { found =>
              val renewed = snapshot.modify(_.evidence).setTo(found).modify(_.versions).setTo(relevant)
              held.set(Some(renewed))
              renewed
            }
          finally loading.unlock()
        else Right(snapshot)

  def refresh(versions: Map[MapTileService.Group, MapTileService.Version])(using
      ReadTx
  ): Either[Problems, SiteTileRepo.Snapshot] =
    loading.lock()
    try
      val relevant = SiteTileRepo.relevant(versions)
      held.get() match
        case Some(snapshot) if snapshot.versions == relevant => Right(snapshot)
        case Some(snapshot) if snapshot.sameRows(relevant)   =>
          SiteTileRepo.evidence(snapshot.rows).map { found =>
            val renewed = snapshot.modify(_.evidence).setTo(found).modify(_.versions).setTo(relevant)
            held.set(Some(renewed))
            renewed
          }
        case Some(_) | None =>
          for
            rows <- SiteTileRepo.rows
            found <- SiteTileRepo.evidence(rows)
          yield
            val snapshot = SiteTileRepo.Snapshot(relevant, rows, found)
            held.set(Some(snapshot))
            snapshot
    finally loading.unlock()

  def candidates(
      snapshot: SiteTileRepo.Snapshot,
      query: MapTileService.Query,
      coordinate: TileCoord,
      settings: MapTileService.Settings
  ): Vector[TileCell.Candidate] =
    val key = SiteTileRepo.key(query, settings, snapshot.versions)
    val mask = tiles.get(key) match
      case Some(kept) => kept
      case None       =>
        val selected = snapshot.selected(SiteTileRepo.window(query, settings))
        tiles.put(key, selected, settings.cacheBytes)
        selected
    snapshot.candidates(query, coordinate, mask)

private[maptiles] object SiteTileRepo:
  private def relevant(
      versions: Map[MapTileService.Group, MapTileService.Version]
  ): Map[MapTileService.Group, MapTileService.Version] =
    versions.filter((group, _) => MapTileService.Layer.Sites.groups.contains(group))

  def window(query: MapTileService.Query, settings: MapTileService.Settings): SiteWindow =
    SiteWindow(
      from = query.events.filter.from.map(SiteWindow.Edge.lift.carried(_)),
      to = query.events.filter.to.map(SiteWindow.Edge.lift.carried(_)),
      modernFrom = SiteWindow.Edge.lift.carried(settings.modernFrom)
    )

  private def rows(using ReadTx): Either[Problems, Vector[(SiteTileRow, TileCell.Candidate)]] =
    val (mx, my) = TileRepo.unitSquare
    sql"""WITH source AS MATERIALIZED (
      SELECT p.id, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, lower(p.period) AS first, upper(p.period) - 1 AS last,
        coalesce((p.properties->>'modern')::boolean, false) AS modern, ${SiteTypesSql.expr(sql"p")} AS site_type,
        CASE WHEN lower(p.period) IS NOT NULL AND upper(p.period) IS NOT NULL THEN (lower(p.period) + (upper(p.period) - 1)) / 2.0 END::float8 AS mid,
        lower_inf(p.period) AND upper_inf(p.period) AS undated
      FROM places p CROSS JOIN LATERAL
      (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
      WHERE ${PlaceSql.site} AND p.geom IS NOT NULL AND NOT ST_IsEmpty(p.geom) AND NOT isempty(p.period)
        AND ${PlaceSql.dated} AND ${PlaceSql.informative})
      SELECT id, lon, lat, first, last, modern, site_type, mid, undated, $mx, $my FROM source ORDER BY id COLLATE "C" """
      .query[SiteTileRow.Tuple]
      .rows
      .map(_.map { tuple =>
        val row = SiteTileRow.fromTuple(tuple)
        row -> row.candidate
      })

  private def evidence(
      rows: Vector[(SiteTileRow, TileCell.Candidate)]
  )(using ReadTx): Either[Problems, Map[TileCell.Key, Vector[SiteWindow.Span]]] =
    val ids = rows.collect { case (row, _) if row.needsEvidence => row.id }
    if ids.isEmpty then Right(Map.empty)
    else
      sql"""SELECT place, first, last FROM (
              SELECT fp.place_id AS place, lower(f.period) AS first, upper(f.period) - 1 AS last
              FROM finding_places fp JOIN findings f ON f.id = fp.finding_id
              WHERE fp.place_id = ANY($ids::text[]) AND NOT isempty(f.period)
                AND NOT (lower_inf(f.period) AND upper_inf(f.period))
              UNION ALL
              SELECT e.place_id, lower(e.outer_span), upper(e.outer_span) - 1 FROM events e
              WHERE e.place_id = ANY($ids::text[]) AND NOT isempty(e.outer_span)
                AND NOT (lower_inf(e.outer_span) AND upper_inf(e.outer_span))
            ) spans ORDER BY place COLLATE "C", first NULLS FIRST, last NULLS LAST"""
        .query[(TileCell.Key, Option[SiteWindow.Edge], Option[SiteWindow.Edge])]
        .rows
        .map(_.groupMap(_._1)((_, start, end) => SiteWindow.Span(start = start, end = end)))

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
      evidence: Map[TileCell.Key, Vector[SiteWindow.Span]]
  ):
    def sameRows(other: Map[MapTileService.Group, MapTileService.Version]): Boolean =
      versions.get(MapTileService.Group.Places) == other.get(MapTileService.Group.Places)

    def selected(window: SiteWindow): Vector[Byte] =
      rows.map { (row, _) =>
        if window.includes(row.span, row.modern, evidence.getOrElse(row.id, Vector.empty)) then 1.toByte
        else 0.toByte
      }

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
