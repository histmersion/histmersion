package com.histmersion.domain.catalogue.places

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.rows
import com.histmersion.domain.catalogue.places.stored.*
import java.lang.StringBuilder
import java.util.Locale

private[places] object PlaceGeoQueries:
  import PostgresPlaceRepository.*

  def geo(asked: Place.Geo, modernFrom: Year)(using ReadTx): Either[Problems, PlaceService.GeoJson] =
    val kindText = asked.kind.map(k => Place.Kind.rawOf(k).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty)
    val window = asked.time match
      case Place.Geo.Time.Always          => None
      case Place.Geo.Time.At(year)        => Some((year, year))
      case Place.Geo.Time.Within(f, t, _) => Some((f, t))
    val within: Option[Place.Geo.Time.Within] = asked.time match
      case Place.Geo.Time.Within(from, to, latest) => Some(Place.Geo.Time.Within(from = from, to = to, latest = latest))
      case Place.Geo.Time.Always                   => None
      case Place.Geo.Time.At(_)                    => None
    val where = List(
      Some(sql"p.geom IS NOT NULL"),
      Some(sql"p.label !~* $uninformativeLabel"),
      Some(
        if window.isEmpty then sql"NOT ${modernSql(sql"p")}"
        else sql"${inTimeSql(sql"p", window, kindText, modernFrom)}"
      ),
      kindText.map(v => sql"p.kind = $v"),
      window.map(_ => sql"NOT $undatedImportSql"),
      window.map(_ => sql"NOT (p.kind = 'polity' AND p.shape_dim = 0 AND ${undatedSql(sql"p")})")
    ).flatten
    val rest = where.foldLeft(sql"true")((acc, frag) => sql"$acc AND $frag")
    val cols =
      sql"""SELECT p.id, p.kind, $sourceTierSql AS tier, p.label_norm AS norm, p.shape_area AS area, p.shape_box AS bb, ${timeBasisSql(
          sql"p"
        )} AS basis${if within.isDefined then sql", p.period AS per" else sql""} FROM places p WHERE """
    val imported =
      if window.isEmpty then sql" AND NOT $curatedSql AND p.id IN (SELECT fp.place_id FROM finding_places fp)"
      else
        sql" AND NOT $curatedSql AND $datedImportSql AND EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = p.id OFFSET 0)"
    val live =
      sql"WITH ${windowCte(window, modernFrom)}, live AS ($cols$rest AND $curatedSql UNION ALL $cols$rest$imported)"
    val shadowed =
      if window.isEmpty then sql", shadowed AS (SELECT NULL::text AS id WHERE false)"
      else
        sql""", shadowed AS (SELECT DISTINCT lo.id FROM (SELECT * FROM live WHERE tier > (SELECT min(tier) FROM live)) lo
              JOIN (SELECT * FROM live WHERE tier < (SELECT max(tier) FROM live)) hi
                ON hi.tier < lo.tier AND hi.kind = lo.kind AND hi.bb && lo.bb
              CROSS JOIN LATERAL (SELECT geom FROM places WHERE id = hi.id OFFSET 0) gh
              CROSS JOIN LATERAL (SELECT geom FROM places WHERE id = lo.id OFFSET 0) gl
              WHERE hi.norm = lo.norm OR (ST_Intersects(gh.geom, gl.geom) AND ST_Area(ST_Intersection(ST_MakeValid(gh.geom), ST_MakeValid(gl.geom))) > $sameStateOverlap * least(hi.area, lo.area)))"""
    val (shown, drawn) =
      within match
        case None    => (sql"", sql"live WHERE id NOT IN (SELECT id FROM shadowed)")
        case Some(w) =>
          val (lo, hi) = (w.from, w.to)
          val (edge, anchor) =
            if Place.Geo.Time.Latest.rawOf(w.latest) then (sql"ee", sql"max") else (sql"es", sql"min")
          (
            sql""", kept AS (SELECT live.*, greatest($lo::bigint, coalesce(lower(per), $lo::bigint)) AS es, least($hi::bigint, coalesce(upper(per) - 1, $hi::bigint)) AS ee FROM live WHERE id NOT IN (SELECT id FROM shadowed)),
                  shown AS (SELECT id, kind, tier, norm, area, bb, basis FROM (SELECT kept.*, $anchor($edge) OVER (PARTITION BY kind, coalesce(nullif(norm, ''), id)) AS anchor FROM kept) v WHERE v.$edge = v.anchor)""",
            sql"shown"
          )
    val limit = asked.limit.map(l => Place.Geo.Limit.rawOf(l)).getOrElse(Int.MaxValue).max(1)
    val rows =
      sql"""$live$shadowed$shown
            SELECT l.id, p.label, l.kind, $startCol AS ps, $endCol AS pe, $datingCol AS dating, l.basis,
                   coalesce(p.shape_dim = 2, false) AS has_boundary,
                   coalesce(p.web_geojson, ST_AsGeoJSON(coalesce(p.geom_clipped, p.geom), 5)) AS geojson,
                   p.site_type
            FROM (SELECT * FROM $drawn ORDER BY area DESC, CASE basis WHEN 'dated' THEN 0 WHEN 'findings' THEN 1 WHEN 'timeless' THEN 2 ELSE 3 END, id LIMIT $limit) l
            JOIN places p ON p.id = l.id
            ORDER BY l.area DESC, CASE l.basis WHEN 'dated' THEN 0 WHEN 'findings' THEN 1 WHEN 'timeless' THEN 2 ELSE 3 END, l.id"""
        .query[GeoRow.Tuple]
        .rows
        .map(_.map(GeoRow.fromTuple))
    rows.map { found =>
      val out = StringBuilder(found.map(row => row.geojson.length + 256).sum + 64)
      val _ = out.append("""{"type":"FeatureCollection","features":[""")
      found.zipWithIndex.foreach { (row, i) =>
        val props =
          s"""{"id":${PlaceService.jsonString(Place.Id.rawOf(row.id))},"label":${PlaceService.jsonString(
              Place.Label.rawOf(row.label)
            )},"kind":${PlaceService.jsonString(
              Place.Kind.rawOf(row.kind)
            )},"hasBoundary":${row.hasBoundary},"dating":"${row.dating}","basis":"${row.basis}"""" +
            row.periodStart.map(v => s""","periodStart":${yearText(v)}""").getOrElse("") +
            row.periodEnd.map(v => s""","periodEnd":${yearText(v)}""").getOrElse("") +
            row.siteType.map(t => s""","siteType":${PlaceService.jsonString(t)}""").getOrElse("") +
            "}"
        val _ = out
          .append(if i == 0 then "" else ",")
          .append("""{"type":"Feature","properties":""")
          .append(props)
          .append(""","geometry":""")
          .append(row.geojson)
          .append('}')
      }
      PlaceService.GeoJson.lifted(out.append("]}").toString)
    }
