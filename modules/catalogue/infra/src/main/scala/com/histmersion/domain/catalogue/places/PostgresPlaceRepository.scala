package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, Carried}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}

final class PostgresPlaceRepository(
    tolerance: GazetteerService.ToleranceKm,
    exchange: Option[Carried.Site] = None,
    shapes: ShapeCache = ShapeCache.off
) extends PlaceService.Repository:
  private def stamped[A](body: => Either[Problems, A])(using WriteTx): Either[Problems, A] = body.map { value =>
    exchange.foreach { site =>
      val at = Bundle.Time.now(site.clock)
      val _ = sql"""UPDATE places SET updated_at = $at
                    WHERE updated_at = now() AND updated_at IS DISTINCT FROM $at""".update.written
      val _ = sql"UPDATE place_aliases SET created_at = $at WHERE created_at = now()".update.written
      val _ =
        sql"UPDATE events SET updated_at = $at WHERE updated_at = now() AND updated_at IS DISTINCT FROM $at".update.written
      val _ = sql"""UPDATE attestations SET updated_at = $at
                    WHERE updated_at = now() AND updated_at IS DISTINCT FROM $at""".update.written
    }
    value
  }

  def counted(using ReadTx): Either[Problems, Figure.Count] =
    sql"SELECT count(*) FROM places".query[Figure.Count].rows.map(_.headOption.getOrElse(Figure.Count(0L)))

  def search(asked: Place.Search, modernFrom: Year, candidates: Place.Search.Candidates)(using
      ReadTx
  ): Either[Problems, Vector[Place.Hit]] =
    PlaceQueries.search(asked, modernFrom, candidates)

  def get(id: Place.Id, asOf: Option[Year], modernFrom: Year)(using
      ReadTx
  ): Either[Problems, Option[Place.Entry]] =
    PlaceQueries.get(id, asOf, modernFrom, shapes)

  def counts(id: Place.Id)(using ReadTx): Either[Problems, Place.Entry.Counts] =
    PlaceQueries.counts(id)

  def children(id: Place.Id, asOf: Option[Year], modernFrom: Year)(using
      ReadTx
  ): Either[Problems, Vector[Place.Summary]] =
    PlaceQueries.children(id, asOf, modernFrom)

  def tree(id: Place.Id, asOf: Option[Year], depth: Option[PlaceService.DepthLimit], modernFrom: Year)(using
      ReadTx
  ): Either[Problems, Vector[Place.TreeRow]] =
    PlaceQueries.tree(id, asOf, depth, modernFrom)

  def footprints(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Footprint]] =
    PlaceQueries.footprints(id, asOf)

  def links(id: Place.Id)(using ReadTx): Either[Problems, Vector[Place.Link]] =
    PlaceQueries.links(id)

  def manualNames(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[ManualName]] =
    PlaceQueries.manualNames(id)

  def overrides(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[OverrideView]] =
    PlaceQueries.overrides(id)

  def geo(asked: Place.Geo, modernFrom: Year)(using ReadTx): Either[Problems, PlaceService.GeoJson] =
    PlaceQueries.geo(asked, modernFrom)

  def aliasOf(id: Place.Id)(using ReadTx): Option[Place.Id] =
    PlaceQueries.aliasOf(id)

  def labelOf(id: Place.Id)(using ReadTx): Option[Place.Label] =
    sql"SELECT label FROM places WHERE id = $id".query[Place.Label].rows.toOption.flatMap(_.headOption)

  def linkedFindings(id: Place.Id)(using ReadTx): Either[Problems, Vector[String]] =
    PlaceWriteQueries.linkedFindings(id)

  def summaryOf(id: Place.Id)(using ReadTx): Either[Problems, Option[Place.Summary]] =
    PlaceWriteQueries.summaryOf(id)

  def addPlace(in: Place.Add)(using WriteTx)(using Creator): Either[Problems, Place.Summary] =
    stamped(PlaceWriteQueries.addPlace(in, exchange.map(_.fresh(summon[Creator]))))

  def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      WriteTx
  ): Either[Problems, Place.NameChanged] =
    stamped(PlaceWriteQueries.addName(id = id, name = name, lang = lang))

  def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      WriteTx
  ): Either[Problems, Place.NameChanged] =
    stamped(PlaceWriteQueries.removeName(id = id, name = name, lang = lang))

  def setOverride(id: Place.Id, edit: Place.OverrideEdit)(using
      WriteTx
  )(using Creator): Either[Problems, Place.OverrideChanged] =
    stamped(PlaceWriteQueries.setOverride(id, edit, tolerance))

  def merge(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Place.Gone] =
    stamped(PlaceWriteQueries.merge(from = from, into = into))

  def remove(
      id: Place.Id,
      reason: Option[Place.Override.Reason],
      referred: Vector[(Referrer.Label, Place.Problem.Reference)]
  )(using WriteTx): Either[Problems, Place.Gone] =
    stamped(PlaceWriteQueries.remove(id, reason, referred))

  def rename(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Unit] =
    stamped(PlaceWriteQueries.rename(from = from, to = to))

object PostgresPlaceRepository:
  private[places] def startCol = sql"CASE WHEN p.start_unknown THEN NULL ELSE lower(p.period) END"
  private[places] def endCol = sql"upper(p.period) - 1"
  private[places] def namesCol =
    sql"coalesce((SELECT string_agg(DISTINCT n.name, ', ' ORDER BY n.name) FROM place_names n WHERE n.place_id = p.id), '')"
  private[places] def contestedCol = sql"coalesce((p.properties->>'contested')::boolean, false)"
  private[places] def datingCol =
    sql"CASE WHEN p.start_unknown THEN 'end-only' WHEN coalesce(p.import_source, '') IN ('wikidata', 'geonames', 'tgn') AND lower_inf(p.period) AND upper_inf(p.period) THEN 'unknown' ELSE 'stated' END"
  private[places] def summaryCols =
    sql"p.id, p.label, p.kind, $startCol, $endCol, p.source, $namesCol, $contestedCol, $datingCol, p.import_source"
  private[places] def sourceTierSql =
    sql"CASE WHEN p.properties->>'method' = 'ohm-import' THEN 1 WHEN p.properties->>'method' = 'agent-drawn' THEN 3 ELSE 2 END"
  private[places] def importedList: Frag = sql"('wikidata', 'geonames', 'tgn')"
  private[places] def curatedSql: Frag = sql"(p.import_source IS NULL OR p.import_source NOT IN $importedList)"
  private[places] def datedImportSql: Frag =
    sql"(p.import_source IN $importedList AND NOT (lower_inf(p.period) AND upper_inf(p.period)))"
  private[places] def undatedImportSql: Frag =
    sql"(coalesce(p.import_source, '') IN $importedList AND lower_inf(p.period) AND upper_inf(p.period))"
  private[places] val uninformativeLabel = """^\s*(untitled|unnamed(\s+\w+)?)\s*$"""
  private[places] val sameStateOverlap = 0.5

  private[places] def importedSql(alias: Frag): Frag = sql"coalesce($alias.import_source, '') IN $importedList"
  private[places] def modernSql(alias: Frag): Frag = sql"coalesce(($alias.properties->>'modern')::boolean, false)"
  private[places] def undatedSql(alias: Frag): Frag = sql"(lower_inf($alias.period) AND upper_inf($alias.period))"
  private[places] def timelessSql(alias: Frag): Frag =
    sql"(NOT ${importedSql(alias)} AND ($alias.kind = 'feature' OR ($alias.kind = 'region' AND ${modernSql(alias)})))"
  private[places] def timeBasisSql(alias: Frag): Frag =
    sql"CASE WHEN ${timelessSql(alias)} THEN 'timeless' WHEN ${modernSql(alias)} THEN 'modern' WHEN ${undatedSql(alias)} AND $alias.geom IS NULL THEN 'grouping' WHEN ${undatedSql(alias)} THEN 'findings' ELSE 'dated' END"

  private[places] def windowCte(window: Option[(Year, Year)], modernFrom: Year): Frag =
    window.fold(sql"tw AS (SELECT NULL::int8range AS w, false AS modern_on)") { (lo, hi) =>
      sql"tw AS (SELECT int8range($lo::bigint, $hi::bigint, '[]') AS w, $hi::bigint >= $modernFrom::bigint AS modern_on)"
    }

  private[places] def inTimeSql(
      alias: Frag,
      window: Option[(Year, Year)],
      kind: Option[String],
      modernFrom: Year
  ): Frag =
    window.fold(sql"true") { (lo, hi) =>
      val w = sql"int8range($lo::bigint, $hi::bigint, '[]')"
      val modernOn = if Ordering[Year].gteq(hi, modernFrom) then sql"true" else sql"false"
      val modern = modernSql(alias)
      val undated = undatedSql(alias)
      val timeless = timelessSql(alias)
      val overlap = sql"$alias.period && $w"
      val physicalKind = kind.forall(k => k == "feature" || k == "region")
      val lead = if physicalKind then sql"($overlap OR $timeless)" else overlap
      val byFindings =
        sql"EXISTS (SELECT 1 FROM finding_places fp JOIN findings f ON f.id = fp.finding_id WHERE fp.place_id = $alias.id AND f.period && $w AND NOT (lower_inf(f.period) AND upper_inf(f.period)))"
      val byEvents =
        sql"EXISTS (SELECT 1 FROM events e WHERE e.place_id = $alias.id AND e.outer_span && $w AND NOT (lower_inf(e.outer_span) AND upper_inf(e.outer_span)))"
      sql"($lead AND ($timeless OR ($modern AND $modernOn) OR (NOT $undated AND NOT $modern) OR (NOT $modern AND $undated AND $alias.geom IS NULL) OR (NOT $modern AND $undated AND $alias.geom IS NOT NULL AND ($byFindings OR $byEvents))))"
    }

  private[places] def datingOf(raw: String): Place.Summary.Dating =
    raw match
      case "end-only" => Place.Summary.Dating.EndOnly
      case "unknown"  => Place.Summary.Dating.Unknown
      case _          => Place.Summary.Dating.Stated

  private[places] def escapeLike(s: String): String =
    s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

  private[places] def contains(s: String): String = "%" + escapeLike(s) + "%"
  private[places] def startsWith(s: String): String = escapeLike(s) + "%"

  private[places] def yearText(year: Year): String =
    Place.Geo.RawYear.rawOf(Place.Geo.RawYear.lift.carried(year)).toString
