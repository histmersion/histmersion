package com.histmersion
package domain.catalogue.events

import domain.catalogue.events.stored.{
  AssetLinkTarget,
  EventCorrectionRow,
  EventDatingRow,
  EventGeoRow,
  EventLeadRow,
  EventNearbyRow,
  EventRow
}
import domain.catalogue.evidence.Attestation
import domain.catalogue.maptiles.MapTileService
import domain.catalogue.places.Place
import domain.catalogue.stored.{CatalogueRecordJson, CorrectionJson}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import hearth.kindlings.optics.syntax.*

import java.util.Locale

import scala.annotation.tailrec

final class PostgresEventRepository(
    catalogues: Vector[Event.CatalogueInfo],
    linksKm: EventService.Tolerance.Km,
    linksYears: EventService.Tolerance.Years,
    nearFindingsLimit: EventService.Limit,
    leadsKm: EventService.Tolerance.Km,
    leadsYears: EventService.Tolerance.Years,
    exchange: Option[Carried.Site] = None
) extends EventService.Repository,
      EventReadService.Repository:
  private[catalogue] def exchangedAt: Option[Bundle.Time] = exchange.map(site => Bundle.Time.now(site.clock))

  private def stamped(id: Event.Id)(using WriteTx): Unit = exchangedAt.foreach { at =>
    val _ = sql"UPDATE events SET updated_at = $at WHERE id = $id AND updated_at IS DISTINCT FROM $at".update.written
    val _ = sql"UPDATE event_aliases SET created_at = $at WHERE event_id = $id AND created_at = now()".update.written
    val _ = sql"""UPDATE attestations SET updated_at = $at
                  WHERE target_type = ${Attestation.TargetType.Event.wire} AND target_id = $id
                    AND updated_at = now() AND updated_at IS DISTINCT FROM $at""".update.written
    val _ = sql"""UPDATE corrections SET updated_at = $at
                  WHERE target_kind = $eventTarget AND target_id = $id AND updated_at = now()""".update.written
  }

  def namesOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Vector[String]]] =
    for
      label <- labelOf(id)
      names <- sql"""SELECT n.word FROM events e, unnest(e.names) WITH ORDINALITY AS n(word, ord)
        WHERE e.id = $id ORDER BY n.ord""".query[Event.Names].rows
    yield label.map(l => Event.Label.rawOf(l) +: names.map(Event.Names.rawOf).filterNot(_ == Event.Label.rawOf(l)))

  def labelOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Label]] =
    sql"SELECT e.label FROM events e WHERE e.id = $id".query[Event.Label].rows.map(_.headOption)

  private val fromEvents = sql"events e LEFT JOIN places ep ON ep.id = e.place_id"

  private val tierSql =
    sql"CASE WHEN e.citekey IS NOT NULL OR EXISTS (SELECT 1 FROM attestations ta WHERE ta.target_type = ${Attestation.TargetType.Event.wire} AND ta.target_id = e.id) THEN ${Event.Tier.Attested} ELSE ${Event.Tier.Catalogue} END"

  private val catalogueOnly = sql"($tierSql) = ${Event.Tier.Catalogue}"

  private val anchorSql =
    sql"(SELECT CASE WHEN GeometryType(g) = 'POINT' THEN g ELSE ST_PointOnSurface(g) END FROM (SELECT coalesce(e.geom, ep.geom) AS g) x)"

  private val summaryCols =
    sql"e.id, e.label, e.kind, e.not_before, e.begin_by, e.end_from, e.not_after, e.historicity, e.place_id, e.parent_id, e.description, e.citekey, e.scale, ep.kind, GeometryType(e.geom), $tierSql"

  private val orderBy = sql"coalesce(e.not_before, e.begin_by), e.label, e.id"

  private def listWhere(query: Event.Query, keys: Option[Vector[Event.Citekey]]): Frag =
    val ps = List.newBuilder[Frag]
    val periodTitle = List.newBuilder[Frag]
    periodClause(query).foreach(periodTitle += _)
    query.filter.title.foreach(t =>
      periodTitle += sql"e.label ILIKE ${contains(Event.Query.Filter.Title.rawOf(t))} ESCAPE '\\'"
    )
    val inPeriod = periodTitle.result()
    keys match
      case Some(found) =>
        val selected = List.newBuilder[Frag]
        selected += sql"(e.citekey = ANY($found::text[]) OR EXISTS (SELECT 1 FROM attestations ea WHERE ea.target_type = ${Attestation.TargetType.Event.wire} AND ea.target_id = e.id AND ea.citekey = ANY($found::text[])))"
        selected ++= inPeriod
        val sel = selected.result().reduceLeft((a, b) => sql"($a AND $b)")
        if query.context == Event.Query.Context.On then
          val ip = if inPeriod.isEmpty then sql"TRUE" else inPeriod.reduceLeft((a, b) => sql"($a AND $b)")
          ps += sql"($sel OR ($catalogueOnly AND $ip))"
        else ps += sel
      case None => ps ++= inPeriod
    query.tier.foreach(t => ps += sql"($tierSql) = ${Event.Query.Tier.rawOf(t).trim.toLowerCase(Locale.ROOT)}")
    query.area.foreach { a =>
      ps += sql"coalesce(e.geom, ep.geom) && ST_MakeEnvelope(${Place.Lon.rawOf(a.minLon)}, ${Place.Lat.rawOf(a.minLat)}, ${Place.Lon.rawOf(a.maxLon)}, ${Place.Lat.rawOf(a.maxLat)}, 4326)"
    }
    query.text.foreach { t =>
      val c = contains(Event.Query.Text.rawOf(t))
      ps += sql"(e.label ILIKE $c ESCAPE '\\' OR e.description ILIKE $c ESCAPE '\\')"
    }
    EventTaxonomy.condition(query.kind).foreach { cond =>
      if EventTaxonomy.Condition.Negated.rawOf(cond.negate) then ps += sql"NOT (e.kind = ANY(${cond.kinds}::text[]))"
      else ps += sql"e.kind = ANY(${cond.kinds}::text[])"
    }
    query.historicity.foreach(h =>
      ps += sql"e.historicity = ${Event.Query.Historicity.rawOf(h).trim.toLowerCase(Locale.ROOT)}"
    )
    query.placeId.foreach(p => ps += sql"e.place_id = $p")
    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.reduceLeft((a, b) => sql"($a AND $b)")

  private def periodClause(query: Event.Query): Option[Frag] =
    (query.filter.from, query.filter.to) match
      case (None, None) => None
      case _            =>
        Some(
          sql"((${query.filter.from}::bigint IS NULL AND ${query.filter.to}::bigint IS NULL) OR e.outer_span && int8range(${query.filter.from}::bigint, ${query.filter.to}::bigint, '[]'))"
        )

  private def datingByIds(ids: Vector[Event.Id])(using ReadTx): Either[Problems, Map[Event.Id, EventDatingRow]] =
    if ids.isEmpty then Right(Map.empty)
    else
      sql"SELECT e.id, e.central, e.plus_minus, e.dating_method, e.uncertainty, ST_AsText(e.geom) FROM events e WHERE e.id = ANY($ids::text[]) ORDER BY e.id COLLATE \"C\""
        .query[EventDatingRow.Tuple]
        .rows
        .flatMap(EventDatingRow.decoded)
        .map(_.map(r => r.id -> r).toMap)

  private def summaryRows(where: Frag, limit: Option[Int], offset: Int)(using
      ReadTx
  ): Either[Problems, Vector[(EventRow.Tuple, Option[EventDatingRow])]] =
    val size = limit.getOrElse(50).max(1)
    val off = offset.max(0)
    for
      tuples <- sql"SELECT $summaryCols FROM $fromEvents WHERE $where ORDER BY $orderBy LIMIT $size OFFSET $off"
        .query[EventRow.Tuple]
        .rows
      dating <- datingByIds(tuples.map(EventRow.idOf))
    yield tuples.map(t => (t, dating.get(EventRow.idOf(t))))

  def counted(using ReadTx): Either[Problems, Figure.Count] =
    sql"SELECT count(*) FROM events".query[Figure.Count].rows.map(_.headOption.getOrElse(Figure.Count(0L)))

  def list(query: Event.Query, sources: Event.Query.SourceFilter)(using ReadTx): Either[Problems, Event.Page] =
    for
      keys <- sources.sourceKeys(query.filter, query.scope)
      where = listWhere(query, keys)
      size = query.filter.limit.map(Event.Query.Filter.Limit.rawOf(_)).getOrElse(50).max(1)
      off = query.filter.offset.map(Event.Query.Filter.Offset.rawOf(_)).getOrElse(0).max(0)
      total <- sql"SELECT count(*)::int FROM $fromEvents WHERE $where".query[Int].rows.map(_.headOption.getOrElse(0))
      rows <- summaryRows(where, limit = Some(size), offset = off)
    yield
      val events = rows.map((t, d) => EventRow.fromTuple(t, d).event)
      val nextOffset = off.toLong + size.toLong
      Event.Page(
        total = Event.Page.Total.counted(total),
        events = events,
        offset = Event.Page.Offset.counted(off),
        next = Option.when(nextOffset < total.toLong)(Event.Page.Offset.counted(nextOffset.toInt))
      )

  def geo(
      query: Event.Query,
      sources: Event.Query.SourceFilter,
      limit: Event.Geo.Limit,
      tolerance: EventService.GeoTolerance
  )(using
      ReadTx
  ): Either[Problems, Event.Geo.List] =
    for
      keys <- sources.sourceKeys(query.filter, query.scope)
      listed = listWhere(query, keys)
      where = sql"$listed AND e.uncertainty <= 500"
      size = Event.Geo.Limit.rawOf(limit).max(1)
      tol = EventService.GeoTolerance.rawOf(tolerance)
      geoFrom = sql"""$fromEvents
            CROSS JOIN LATERAL (SELECT coalesce(e.geom, ep.geom) AS g, e.geom IS NOT NULL AS own) s
            CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(s.g) = 'POINT' THEN s.g ELSE ST_PointOnSurface(s.g) END AS pt) a"""
      tuples <- sql"SELECT $summaryCols FROM $geoFrom WHERE s.g IS NOT NULL AND $where ORDER BY $orderBy LIMIT $size"
        .query[EventRow.Tuple]
        .rows
      geoRows <-
        sql"""SELECT e.id, ST_Y(a.pt), ST_X(a.pt), s.own, ep.label, GeometryType(s.g) IN ('POLYGON', 'MULTIPOLYGON'),
                          (SELECT max(c.vei) FROM event_catalogue c WHERE c.event_id = e.id),
                          (SELECT max(c.magnitude) FROM event_catalogue c WHERE c.event_id = e.id)
                       FROM $geoFrom WHERE s.g IS NOT NULL AND $where ORDER BY $orderBy LIMIT $size"""
          .query[EventGeoRow.Tuple]
          .rows
          .map(_.map(EventGeoRow.fromTuple))
      unplaced <- sql"SELECT count(*)::int FROM $fromEvents WHERE e.geom IS NULL AND ep.geom IS NULL AND $where"
        .query[Int]
        .rows
        .map(_.headOption.getOrElse(0))
      imprecise <-
        sql"SELECT count(*)::int FROM $fromEvents WHERE coalesce(e.geom, ep.geom) IS NOT NULL AND $listed AND e.uncertainty > 500"
          .query[Int]
          .rows
          .map(_.headOption.getOrElse(0))
      dating <- datingByIds(tuples.map(EventRow.idOf))
      extras = geoRows.map(r => r.id -> r).toMap
      wanted = tuples.collect {
        case t
            if extras.get(EventRow.idOf(t)).exists(_.hasArea) && EventRow
              .fromTuple(t, dating.get(EventRow.idOf(t)))
              .event
              .scale == Event.Scale.Regional =>
          EventRow.idOf(t)
      }
      outlines <-
        if wanted.isEmpty then Right(Map.empty[Event.Id, Event.Geo.Outline])
        else
          sql"SELECT e.id, ST_AsText(ST_SimplifyPreserveTopology(coalesce(e.geom, ep.geom_clipped, ep.geom), $tol), 4) FROM $fromEvents WHERE e.id = ANY($wanted::text[])"
            .query[(Event.Id, Option[GeometryCodec.Wkt])]
            .rows
            .flatMap { rows =>
              val parsed = rows.collect { case (id, Some(wkt)) =>
                GeometryCodec().fromWkt(wkt).map(g => id -> Event.Geo.Outline.lift.carried(g))
              }
              NonEmptyVector
                .from(parsed.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
                .toLeft(parsed.collect { case Right(row) => row }.toMap)
            }
    yield Event.Geo.List(
      events = tuples.map { t =>
        val row = EventRow.fromTuple(t, dating.get(EventRow.idOf(t)))
        val x = extras(EventRow.idOf(t))
        Event.Geo(
          event = row.event,
          lat = Place.Lat.lifted(x.lat),
          lon = Place.Lon.lifted(x.lon),
          anchor = if x.ownGeometry then Event.Geo.Anchor.OwnGeometry else Event.Geo.Anchor.PlaceGeometry,
          placeLabel = x.placeLabel.map(Place.Label.lifted(_)),
          outline = outlines.get(row.id),
          size = EventLeads.size(x.vei, x.magnitude),
          dating = EventPrecision.note(row.central, row.plusMinus, row.datingMethod)
        )
      },
      unplaced = Event.Geo.List.Unplaced.counted(unplaced),
      imprecise = Event.Geo.List.Imprecise.counted(imprecise)
    )

  private[catalogue] def tileCandidates(
      query: Event.Query,
      sources: Event.Query.SourceFilter,
      envelope: Frag,
      undated: MapTileService.Undated
  )(using ReadTx): Either[Problems, Frag] =
    val unbounded = query.modify(_.filter.from).setTo(None).modify(_.filter.to).setTo(None)
    for
      keys <- sources.sourceKeys(query.filter, query.scope)
      allKeys <- sources.sourceKeys(unbounded.filter, unbounded.scope)
    yield
      val selected = listWhere(query.normalized, keys)
      val extra = listWhere(unbounded.normalized, allKeys)
      val open = sql"(lower_inf(e.outer_span) AND upper_inf(e.outer_span))"
      val marked = if undated == MapTileService.Undated.Include then open else sql"false"
      val where = if undated == MapTileService.Undated.Include then
        sql"((e.uncertainty <= 500 AND $selected) OR ($open AND $extra))"
      else sql"(e.uncertainty <= 500 AND $selected)"
      sql"""SELECT e.id AS key, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat, lower(e.outer_span) AS ps, upper(e.outer_span) - 1 AS pe, $marked AS ub
        FROM $fromEvents CROSS JOIN LATERAL (SELECT coalesce(e.geom, ep.geom) AS g) s
        CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(s.g) = 'POINT' THEN s.g ELSE ST_PointOnSurface(s.g) END AS pt) a
        WHERE s.g IS NOT NULL AND s.g && $envelope AND $where"""

  private[catalogue] def tileRecords(ids: Vector[Event.Id])(using ReadTx): Either[Problems, Vector[Event.Geo]] =
    if ids.isEmpty then Right(Vector.empty)
    else
      val joined = sql"""$fromEvents CROSS JOIN LATERAL (SELECT coalesce(e.geom, ep.geom) AS g) s
        CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(s.g) = 'POINT' THEN s.g ELSE ST_PointOnSurface(s.g) END AS pt) a"""
      for
        tuples <- sql"SELECT $summaryCols FROM $fromEvents WHERE e.id = ANY($ids::text[]) ORDER BY e.id COLLATE \"C\""
          .query[EventRow.Tuple]
          .rows
        extras <- sql"""SELECT e.id, ST_Y(a.pt), ST_X(a.pt), e.geom IS NOT NULL, ep.label, GeometryType(s.g) IN ('POLYGON', 'MULTIPOLYGON'),
          (SELECT max(c.vei) FROM event_catalogue c WHERE c.event_id = e.id), (SELECT max(c.magnitude) FROM event_catalogue c WHERE c.event_id = e.id)
          FROM $joined WHERE e.id = ANY($ids::text[]) AND s.g IS NOT NULL ORDER BY e.id COLLATE "C""""
          .query[EventGeoRow.Tuple]
          .rows
          .map(_.map(EventGeoRow.fromTuple))
        datings <- datingByIds(ids)
      yield
        val byId = extras.map(row => row.id -> row).toMap
        tuples.flatMap { tuple =>
          val row = EventRow.fromTuple(tuple, datings.get(EventRow.idOf(tuple)))
          byId.get(row.id).map { extra =>
            Event.Geo(
              event = row.event,
              lat = Place.Lat.lifted(extra.lat),
              lon = Place.Lon.lifted(extra.lon),
              anchor = if extra.ownGeometry then Event.Geo.Anchor.OwnGeometry else Event.Geo.Anchor.PlaceGeometry,
              placeLabel = extra.placeLabel.map(Place.Label.lifted),
              outline = None,
              size = EventLeads.size(extra.vei, extra.magnitude),
              dating = EventPrecision.note(row.central, row.plusMinus, row.datingMethod)
            )
          }
        }

  def get(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Entry]] =
    for
      head <- sql"SELECT $summaryCols FROM $fromEvents WHERE e.id = $id"
        .query[EventRow.Tuple]
        .rows
        .map(_.headOption)
      entry <- head match
        case None        => Right(None)
        case Some(tuple) =>
          val row = EventRow.fromTuple(tuple)
          for
            dating <-
              sql"SELECT e.id, e.central, e.plus_minus, e.dating_method, e.uncertainty, ST_AsText(e.geom) FROM events e WHERE e.id = $id"
                .query[EventDatingRow.Tuple]
                .rows
                .flatMap(EventDatingRow.decoded)
                .map(_.headOption)
            parent <- row.parentId match
              case None      => Right(None)
              case Some(pid) =>
                sql"SELECT $summaryCols FROM $fromEvents WHERE e.id = $pid"
                  .query[EventRow.Tuple]
                  .rows
                  .flatMap(ts =>
                    datingByIds(ts.map(EventRow.idOf))
                      .map(ds => ts.map(t => EventRow.fromTuple(t, ds.get(EventRow.idOf(t)))).headOption.map(_.event))
                  )
            children <- sql"SELECT $summaryCols FROM $fromEvents WHERE e.parent_id = $id ORDER BY $orderBy"
              .query[EventRow.Tuple]
              .rows
              .flatMap(ts =>
                datingByIds(ts.map(EventRow.idOf))
                  .map(ds => ts.map(t => EventRow.fromTuple(t, ds.get(EventRow.idOf(t)))).map(_.event))
              )
            datings <-
              sql"SELECT event_id, citekey, not_before, begin_by, end_from, not_after, method, note FROM event_datings WHERE event_id = $id ORDER BY citekey"
                .query[
                  (
                      (Event.Id, Event.Citekey, Option[Year], Option[Year]),
                      (Option[Year], Option[Year], Option[Event.Dating.Method], Option[Event.Dating.Note])
                  )
                ]
                .rows
                .map(_.map { case ((eid, ck, nb, bb), (ef, na, m, n)) =>
                  Event.Dating(
                    eventId = eid,
                    citekey = ck,
                    timeSpan = Event.TimeSpan(notBefore = nb, beginBy = bb, endFrom = ef, notAfter = na),
                    method = m,
                    note = n
                  )
                })
            edges <-
              sql"SELECT src_id, dst_id, kind, citekey, note FROM event_edges WHERE src_id = $id OR dst_id = $id ORDER BY kind, src_id, dst_id"
                .query[((Event.Id, Event.Id, Event.Edge.Kind), (Event.Citekey, Option[Event.Edge.Note]))]
                .rows
                .map(_.map { case ((s, d, k), (ck, n)) =>
                  Event.Edge(srcId = s, dstId = d, kind = k, citekey = ck, note = n)
                })
            participants <-
              sql"SELECT event_id, actor, role, citekey FROM event_participants WHERE event_id = $id ORDER BY role, actor"
                .query[(Event.Id, Event.Participant.Actor, Event.Participant.Role, Option[Event.Citekey])]
                .rows
                .map(_.map((eid, a, r, ck) => Event.Participant(eventId = eid, actor = a, role = r, citekey = ck)))
            names <- sql"SELECT unnest(e.names) FROM events e WHERE e.id = $id"
              .query[String]
              .rows
              .map(_.map(Event.Names.lifted(_)).filterNot(n => Event.Names.rawOf(n) == Event.Label.rawOf(row.label)))
            catalogue <- sql"SELECT e.catalogue FROM events e WHERE e.id = $id"
              .query[Option[String]]
              .rows
              .map(_.headOption.flatten.map(Event.Catalogue.lifted(_)))
            wikidata <- sql"SELECT e.wikidata FROM events e WHERE e.id = $id"
              .query[Option[String]]
              .rows
              .map(_.headOption.flatten.map(Event.Wikidata.lifted(_)))
            creatorCreated <- sql"SELECT e.creator::text, ${second(sql"e.created_at")} FROM events e WHERE e.id = $id"
              .query[(Option[String], Option[String])]
              .rows
              .map(_.headOption)
            corrections <- correctionsOf(id)
            refs <- catalogueRefsOf(id)
            candidates <- candidatesOf(id)
            sources <- attestingSources(id)
            findings <- nearFindings(
              id,
              EventService.Tolerance.Km.rawOf(linksKm),
              EventService.Tolerance.Years.rawOf(linksYears),
              EventService.Limit.rawOf(nearFindingsLimit)
            )
            lead <- leadOf(id)
          yield
            val (creator, createdAt) = creatorCreated.getOrElse((None, None))
            val full = EventRow.fromTuple(tuple, dating)
            val event = full.event
              .modify(_.names)
              .setTo(names)
              .modify(_.catalogue)
              .setTo(catalogue)
              .modify(_.wikidata)
              .setTo(wikidata)
              .modify(_.geometry)
              .setTo(dating.flatMap(_.geometry))
              .modify(_.creator)
              .setTo(creator.flatMap(StoredCreator.read(_)))
              .modify(_.createdAt)
              .setTo(createdAt.map(Event.CreatedAt.lifted(_)))
            Some(
              Event.Entry(
                event = event,
                parent = parent,
                children = children,
                datings = datings,
                edges = edges,
                participants = participants,
                corrections = corrections,
                catalogueRefs = refs,
                sources = sources,
                findings = findings,
                candidates = candidates,
                lead = lead,
                articles = Vector.empty,
                media = Vector.empty
              )
            )
    yield entry

  private def second(column: Frag): Frag = sql"""to_char($column AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')"""

  private val correctionCols =
    sql"""c.id, c.target_kind, c.target_id, c.field, c.value::text, c.upstream_value::text, c.status, c.upstream,
          c.upstream_now::text, ${second(sql"c.created_at")}, ${second(sql"c.checked_at")}"""

  private val eventTarget = Event.Correction.TargetKind.Event

  private def correctionsWhere(status: Option[Event.Correction.Status], event: Option[Event.Id]): Frag =
    val target = event.fold(sql"")(e => sql" AND c.target_id = $e")
    val stated =
      status.fold(sql" AND c.status <> ${Event.Correction.Status.Agreed.wire}")(s => sql" AND c.status = ${s.wire}")
    sql"c.target_kind = $eventTarget$target$stated"

  private def correctionsQuery(
      status: Option[Event.Correction.Status],
      event: Option[Event.Id],
      limit: Int,
      offset: Int
  )(using ReadTx): Either[Problems, Vector[Event.Correction]] =
    val where = correctionsWhere(status, event)
    sql"""SELECT $correctionCols, e.label FROM corrections c
          LEFT JOIN events e ON c.target_kind = $eventTarget AND e.id = c.target_id
          WHERE $where
          ORDER BY c.status = ${Event.Correction.Status.Conflict.wire} DESC, c.target_id COLLATE "C",
                   c.field COLLATE "C", c.id
          LIMIT ${limit.max(1)} OFFSET ${offset.max(0)}"""
      .query[EventCorrectionRow.Tuple]
      .rows
      .flatMap(EventCorrectionRow.corrections)

  private def catalogueRefsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.CatalogueRef]] =
    sql"""SELECT provider, provider_id, url, vei, magnitude, deaths, ${second(sql"retrieved_at")}
          FROM event_catalogue WHERE event_id = $id ORDER BY provider COLLATE "C", provider_id COLLATE "C""""
      .query[((String, String, Option[String], Option[Int]), (Option[Double], Option[Long], Option[String]))]
      .rows
      .map(_.map { case ((provider, providerId, url, vei), (magnitude, deaths, retrievedAt)) =>
        val info = catalogues.find(c => Event.CatalogueInfo.Id.rawOf(c.id) == provider)
        Event.CatalogueRef(
          provider = Event.Catalogue.lifted(provider),
          providerId = Event.CatalogueRef.ProviderId.lifted(providerId),
          url = url.map(Event.CatalogueRef.Url.lifted(_)),
          title = info
            .map(i => Event.CatalogueRef.Title.lifted(Event.CatalogueInfo.Title.rawOf(i.title)))
            .getOrElse(Event.CatalogueRef.Title.lifted(provider)),
          licence = info
            .map(i => Event.CatalogueRef.Licence.lifted(Event.CatalogueInfo.Licence.rawOf(i.licence)))
            .getOrElse(Event.CatalogueRef.Licence.unregistered),
          citation = info
            .map(i => Event.CatalogueRef.Citation.lifted(Event.CatalogueInfo.Citation.rawOf(i.citation)))
            .getOrElse(Event.CatalogueRef.Citation.unregistered(Event.Catalogue.lifted(provider))),
          vei = vei.map(Event.CatalogueRef.Vei.lifted),
          magnitude = magnitude.map(Event.CatalogueRef.Magnitude.lifted),
          deaths = deaths.map(Event.CatalogueRef.Deaths.lifted),
          retrievedAt = retrievedAt.map(Event.CatalogueRef.RetrievedAt.lifted(_))
        )
      })

  private def candidatesOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Candidate]] =
    for
      rows <-
        sql"SELECT c.event_id, c.citekey, c.score, c.status, s.title FROM event_link_candidates c LEFT JOIN sources s ON s.citekey = c.citekey WHERE c.event_id = $id AND c.status = ${Event.Candidate.Status.Proposed.wire} ORDER BY c.score DESC, c.citekey"
          .query[((Event.Id, Event.Citekey, Double, String), Option[String])]
          .rows
      findings <-
        sql"SELECT c.citekey, f FROM event_link_candidates c, unnest(c.findings) f WHERE c.event_id = $id AND c.status = ${Event.Candidate.Status.Proposed.wire}"
          .query[(String, String)]
          .rows
      passages <-
        sql"SELECT c.citekey, p->>'name', p->>'quote', (p->>'start')::bigint, (p->>'end')::bigint, p->>'context' FROM event_link_candidates c, jsonb_array_elements(c.passages) p WHERE c.event_id = $id AND c.status = ${Event.Candidate.Status.Proposed.wire}"
          .query[
            (
                (Event.Citekey, Event.Candidate.Passage.Name, Event.Candidate.Passage.Quote),
                (Event.Candidate.Passage.Start, Event.Candidate.Passage.End, Event.Candidate.Passage.Context)
            )
          ]
          .rows
      reasons <-
        sql"SELECT c.citekey, r FROM event_link_candidates c, unnest(c.reasons) r WHERE c.event_id = $id AND c.status = ${Event.Candidate.Status.Proposed.wire}"
          .query[(String, String)]
          .rows
    yield
      val findingsBy = findings.groupMap(_._1)(_._2)
      val passagesBy = passages.groupMap(_._1._1) { case ((_, name, quote), (start, end, context)) =>
        Event.Candidate.Passage(name = name, quote = quote, start = start, end = end, context = context)
      }
      val reasonsBy = reasons.groupMap(_._1)(_._2)
      rows.map { case ((eventId, citekey, score, _), title) =>
        val key = Event.Citekey.rawOf(citekey)
        Event.Candidate(
          eventId = eventId,
          citekey = citekey,
          score = Event.Candidate.Score.lifted(score),
          status = Event.Candidate.Status.Proposed,
          findings = findingsBy.getOrElse(key, Vector.empty).map(Event.Candidate.Finding.lifted(_)),
          passages = passagesBy.getOrElse(citekey, Vector.empty),
          reasons = reasonsBy.getOrElse(key, Vector.empty).map(Event.Candidate.Reason.lifted(_)),
          title = title.map(Event.Candidate.Title.lifted(_))
        )
      }

  private def attestingSources(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.SourceRef]] =
    for
      own <-
        sql"SELECT s.citekey, s.title, s.year FROM events e JOIN sources s ON s.citekey = e.citekey WHERE e.id = $id"
          .query[(Event.Citekey, Option[String], Option[Int])]
          .rows
      att <-
        sql"SELECT DISTINCT ON (a.citekey) a.citekey, s.title, s.year, a.quote FROM attestations a JOIN sources s ON s.citekey = a.citekey WHERE a.target_type = ${Attestation.TargetType.Event.wire} AND a.target_id = $id ORDER BY a.citekey, a.id"
          .query[(Event.Citekey, Option[String], Option[Int], Option[String])]
          .rows
    yield
      val ownRefs = own.map((ck, t, y) =>
        Event.SourceRef(
          citekey = ck,
          title = t.map(Event.SourceRef.Title.lifted(_)),
          year = y.flatMap(v => Year.lift.parsed(Event.RawYear.lifted(v.toLong)).toOption),
          via = Event.SourceRef.Via.lifted("citekey"),
          quote = None
        )
      )
      val attRefs = att
        .filterNot(a => own.exists(_._1 == a._1))
        .map((ck, t, y, q) =>
          Event.SourceRef(
            citekey = ck,
            title = t.map(Event.SourceRef.Title.lifted(_)),
            year = y.flatMap(v => Year.lift.parsed(Event.RawYear.lifted(v.toLong)).toOption),
            via = Event.SourceRef.Via.lifted("attestation"),
            quote = q.map(Event.SourceRef.Quote.lifted(_))
          )
        )
      ownRefs ++ attRefs

  def nearFindingsPublic(
      id: Event.Id,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit
  )(using ReadTx): Either[Problems, Vector[Event.FindingRef]] =
    nearFindings(
      id,
      EventService.Tolerance.Km.rawOf(km),
      EventService.Tolerance.Years.rawOf(years),
      EventService.Limit.rawOf(limit)
    )

  private def nearFindings(id: Event.Id, km: Double, years: Long, limit: Int)(using
      ReadTx
  ): Either[Problems, Vector[Event.FindingRef]] =
    val dy = km / 111.32
    val meters = km * 1000.0
    sql"""WITH ev AS (
            SELECT $anchorSql AS pt, e.outer_span AS span
            FROM events e LEFT JOIN places ep ON ep.id = e.place_id WHERE e.id = $id)
          SELECT f.id, f.citekey, f.claim,
                 ST_Distance(f.geom::geography, ev.pt::geography) / 1000.0,
                 CASE WHEN f.period && ev.span THEN 0
                      ELSE greatest(lower(f.period) - (upper(ev.span) - 1), lower(ev.span) - (upper(f.period) - 1)) END,
                 lower(f.period), upper(f.period) - 1
          FROM ev JOIN findings f
            ON f.geom IS NOT NULL AND ev.pt IS NOT NULL AND ev.span IS NOT NULL
           AND NOT lower_inf(f.period) AND NOT upper_inf(f.period)
           AND f.geom && ST_Expand(ev.pt, $dy / greatest(cos(radians(ST_Y(ev.pt))), 0.05), $dy)
           AND ST_DWithin(f.geom::geography, ev.pt::geography, $meters)
           AND f.period && int8range(lower(ev.span) - $years, upper(ev.span) - 1 + $years, '[]')
          ORDER BY 5, 4, f.id LIMIT ${limit.max(1)}"""
      .query[((String, String, String, Double), (Long, Option[Long], Option[Long]))]
      .rows
      .map(_.map { case ((fid, ck, claim, kmValue), (yearGap, ps, pe)) =>
        Event.FindingRef(
          id = Event.FindingRef.Id.lifted(fid),
          citekey = Event.Citekey.lifted(ck),
          claim = Event.FindingRef.Claim.lifted(claim),
          km = Event.FindingRef.Km.lifted(kmValue),
          yearGap = Event.FindingRef.YearGap.lifted(yearGap.max(0L)),
          periodStart = ps.flatMap(v => Year.lift.parsed(Event.RawYear.lifted(v)).toOption),
          periodEnd = pe.flatMap(v => Year.lift.parsed(Event.RawYear.lifted(v)).toOption)
        )
      })

  def corrections(
      status: Option[Event.Correction.Status],
      event: Option[Event.Id],
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using ReadTx): Either[Problems, Event.Correction.Page] =
    for
      total <- correctionsCount(status, event)
      rows <- correctionsQuery(
        status = status,
        event = event,
        limit = EventService.Limit.rawOf(limit),
        offset = EventService.Offset.rawOf(offset)
      )
    yield Event.Correction.Page(Event.Correction.Page.Total.counted(total), rows)

  private def correctionsCount(status: Option[Event.Correction.Status], event: Option[Event.Id])(using
      ReadTx
  ): Either[Problems, Int] =
    sql"SELECT count(*)::int FROM corrections c WHERE ${correctionsWhere(status, event)}"
      .query[Int]
      .rows
      .map(_.headOption.getOrElse(0))

  def leads(
      query: Event.Query,
      sources: Event.Query.SourceFilter,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using ReadTx): Either[Problems, Event.Lead.Page] =
    for
      keys <- sources.sourceKeys(query.filter, query.scope)
      kmValue = EventService.Tolerance.Km.rawOf(km)
      where =
        sql"${listWhere(query, keys)} AND $catalogueOnly AND NOT EXISTS (SELECT 1 FROM event_link_candidates eligible WHERE eligible.event_id = e.id AND eligible.status = ${Event.Candidate.Status.Confirmed.wire})"
      yearsValue = EventService.Tolerance.Years.rawOf(years)
      size = EventService.Limit.rawOf(limit).max(1)
      off = EventService.Offset.rawOf(offset).max(0)
      total <- sql"SELECT count(*)::int FROM $fromEvents WHERE $where".query[Int].rows.map(_.headOption.getOrElse(0))
      rows <- leadRows(where, kmValue, yearsValue, limit = size, offset = off)
    yield
      val facts = rows.map(leadFacts(_, km, years))
      Event.Lead.Page(Event.Lead.Page.Total.counted(total), facts.flatMap(EventLeads.of))

  def nearby(asked: Event.Lead.Nearby.Asked, settings: Event.Lead.Nearby.Settings)(using
      ReadTx
  ): Either[Problems, Vector[Event.Lead.Nearby]] =
    val meters = EventService.Tolerance.Km.rawOf(settings.km) * 1000.0
    val vei = Event.CatalogueRef.Vei.rawOf(settings.largeVei)
    val magnitude = Event.CatalogueRef.Magnitude.rawOf(settings.largeMagnitude)
    val candidates = Event.Lead.Nearby.candidates(settings)
    val window = asked.period.fold(sql"'(,)'::int8range")(period =>
      sql"int8range(${period.start.rawValue}, ${period.end.rawValue}, '[]')"
    )
    for
      rows <- nearbyRows(
        asked = asked,
        window = window,
        meters = meters,
        vei = vei,
        magnitude = magnitude,
        candidates = candidates
      )
      names <-
        if rows.isEmpty then Right(Vector.empty)
        else
          sql"""SELECT e.id, n.word FROM events e, unnest(e.names) WITH ORDINALITY AS n(word, ord)
                WHERE e.id = ANY(${rows.map(_.id)}::text[]) ORDER BY e.id, n.ord"""
            .query[(Event.Id, Event.Names)]
            .rows
    yield rows.map(row =>
      Event.Lead.Nearby.of(row.found(names.collect { case (id, name) if id == row.id => name }), catalogues)
    )

  private def nearbyRows(
      asked: Event.Lead.Nearby.Asked,
      window: Frag,
      meters: Double,
      vei: Int,
      magnitude: Double,
      candidates: Int
  )(using ReadTx): Either[Problems, Vector[EventNearbyRow]] =
    sql"""WITH fs AS (
            SELECT f.geom FROM findings f
            WHERE f.citekey = ANY(${asked.citekeys}::text[]) AND f.geom IS NOT NULL
              AND NOT lower_inf(f.period) AND NOT upper_inf(f.period)
              AND f.period && $window)
          SELECT e.id, e.label, e.kind, e.not_before, e.begin_by, e.end_from, e.not_after,
                 (SELECT max(c.vei) FROM event_catalogue c WHERE c.event_id = e.id),
                 (SELECT max(c.magnitude) FROM event_catalogue c WHERE c.event_id = e.id),
                 (SELECT count(*)::int FROM fs WHERE ST_DWithin(fs.geom::geography, a.pt::geography, $meters)),
                 e.catalogue
          FROM events e LEFT JOIN places ep ON ep.id = e.place_id
          CROSS JOIN LATERAL (SELECT $anchorSql AS pt) a
          WHERE e.catalogue IS NOT NULL AND a.pt IS NOT NULL AND e.outer_span IS NOT NULL
            AND e.outer_span && $window
            AND (e.kind = 'war' OR EXISTS (SELECT 1 FROM event_catalogue c WHERE c.event_id = e.id
                   AND (c.vei >= $vei OR c.magnitude >= $magnitude)))
            AND EXISTS (SELECT 1 FROM fs WHERE ST_DWithin(fs.geom::geography, a.pt::geography, $meters))
          ORDER BY 10 DESC, e.id LIMIT ${candidates.max(1)}"""
      .query[EventNearbyRow.Tuple]
      .rows
      .map(_.map(EventNearbyRow.fromTuple))

  private def leadOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Lead]] =
    leadRows(
      sql"e.id = $id",
      EventService.Tolerance.Km.rawOf(leadsKm),
      EventService.Tolerance.Years.rawOf(leadsYears),
      limit = 1,
      offset = 0
    )
      .map(
        _.map(leadFacts(_, leadsKm, leadsYears))
          .flatMap(EventLeads.of)
          .headOption
      )

  private def leadRows(where: Frag, km: Double, years: Long, limit: Int, offset: Int)(using
      ReadTx
  ): Either[Problems, Vector[EventLeadRow]] =
    val dy = km / 111.32
    val meters = km * 1000.0
    sql"""SELECT e.id, e.label, e.kind, e.not_before, e.begin_by, e.end_from, e.not_after,
                 $tierSql AS tier,
                 (SELECT max(c.vei) FROM event_catalogue c WHERE c.event_id = e.id),
                 (SELECT max(c.magnitude) FROM event_catalogue c WHERE c.event_id = e.id),
                 (SELECT count(*)::int FROM findings f
                   WHERE a.pt IS NOT NULL AND e.outer_span IS NOT NULL AND f.geom IS NOT NULL
                     AND NOT lower_inf(f.period) AND NOT upper_inf(f.period)
                     AND f.geom && ST_Expand(a.pt, $dy / greatest(cos(radians(ST_Y(a.pt))), 0.05), $dy)
                     AND ST_DWithin(f.geom::geography, a.pt::geography, $meters)
                     AND f.period && int8range(lower(e.outer_span) - $years, upper(e.outer_span) - 1 + $years, '[]')),
                 (SELECT count(*)::int FROM event_link_candidates k WHERE k.event_id = e.id AND k.status = ${Event.Candidate.Status.Proposed.wire}),
                 (SELECT count(*)::int FROM event_link_candidates k WHERE k.event_id = e.id AND k.status = ${Event.Candidate.Status.Confirmed.wire})
               FROM events e LEFT JOIN places ep ON ep.id = e.place_id
               CROSS JOIN LATERAL (SELECT $anchorSql AS pt) a
               WHERE $where
               ORDER BY $catalogueOnly DESC,
                        (SELECT coalesce(max(c.vei), 0) + coalesce(max(c.magnitude), 0) FROM event_catalogue c WHERE c.event_id = e.id) DESC,
                        coalesce(e.not_before, e.begin_by), e.id
               LIMIT ${limit.max(1)} OFFSET ${offset.max(0)}"""
      .query[EventLeadRow.Tuple]
      .rows
      .map(_.map(EventLeadRow.fromTuple))

  private def leadFacts(
      row: EventLeadRow,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years
  ): EventLeads.Facts =
    EventLeads.Facts(
      eventId = row.id,
      label = row.label,
      kind = row.kind,
      timeSpan = Event
        .TimeSpan(notBefore = row.notBefore, beginBy = row.beginBy, endFrom = row.endFrom, notAfter = row.notAfter),
      tier = row.tier,
      vei = row.vei,
      magnitude = row.magnitude,
      findingsNear = Event.Lead.FindingsNear.counted(row.findingsNear),
      km = km,
      years = years,
      proposed = Event.Lead.Candidates.counted(row.proposed),
      attesting = Event.Lead.Candidates.counted(row.attesting)
    )

  def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]] =
    sql"SELECT event_id FROM event_aliases WHERE alias = $id"
      .query[Event.Id]
      .rows
      .map(_.headOption)

  def exists(id: Event.Id)(using ReadTx): Either[Problems, Boolean] =
    sql"SELECT 1 FROM events WHERE id = $id".query[Int].rows.map(_.nonEmpty)

  private val sameSpan =
    sql"(events.not_before, events.begin_by, events.end_from, events.not_after) IS NOT DISTINCT FROM (EXCLUDED.not_before, EXCLUDED.begin_by, EXCLUDED.end_from, EXCLUDED.not_after)"

  def missing(references: Vector[Event.Link])(using ReadTx): Either[Problems, Vector[Event.Link]] =
    val places = references.collect { case Event.Link.ToPlace(id) => id }
    val events = references.collect { case Event.Link.ToEvent(id) => id }
    for
      foundPlaces <-
        if places.isEmpty then Right(Vector.empty[Place.Id])
        else sql"SELECT id FROM places WHERE id = ANY($places::text[]) ORDER BY id".query[Place.Id].rows
      foundEvents <-
        if events.isEmpty then Right(Vector.empty[Event.Id])
        else sql"SELECT id FROM events WHERE id = ANY($events::text[]) ORDER BY id".query[Event.Id].rows
    yield references.filter {
      case Event.Link.ToPlace(id) => !foundPlaces.contains(id)
      case Event.Link.ToEvent(id) => !foundEvents.contains(id)
    }

  def put(id: Event.Id, in: Event.Put, at: Event.CreatedAt)(using WriteTx, Creator): Either[Problems, Unit] =
    val creator = summon[Creator]
    val mark = exchange.map(_.fresh(creator))
    val geom = in.geometry
    val scale = in.scale
    val _ =
      sql"""INSERT INTO events (id, label, kind, not_before, begin_by, end_from, not_after,
                              historicity, geom, place_id, parent_id, description, citekey, scale, creator, created_at,
                              uid, origin, updated_at)
          VALUES ($id, ${in.label}, ${in.kind},
                  ${in.timeSpan.notBefore}, ${in.timeSpan.beginBy},
                  ${in.timeSpan.endFrom}, ${in.timeSpan.notAfter},
                  ${in.historicity},
                  CASE WHEN $geom::text IS NULL THEN NULL
                       ELSE ST_SetSRID(ST_GeomFromGeoJSON($geom::text), 4326) END,
                  ${in.placeId}, ${in.parentId}, ${in.description}, ${in.citekey}, $scale,
                  ${StoredCreator.column(creator)}, $at::timestamptz,
                  coalesce(${mark.map(_.uid)}::uuid, uuidv7()),
                  coalesce(${mark.map(_.origin)}::uuid, histmersion_instance_id()),
                  coalesce(${mark.map(_.updated)}::timestamptz, now()))
          ON CONFLICT (id) DO UPDATE SET
            label = EXCLUDED.label, kind = EXCLUDED.kind,
            not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by,
            end_from = EXCLUDED.end_from, not_after = EXCLUDED.not_after,
            historicity = EXCLUDED.historicity, geom = EXCLUDED.geom,
            place_id = EXCLUDED.place_id, parent_id = EXCLUDED.parent_id,
            description = EXCLUDED.description, citekey = EXCLUDED.citekey,
            scale = EXCLUDED.scale,
            central = CASE WHEN $sameSpan THEN events.central END,
            plus_minus = CASE WHEN $sameSpan THEN events.plus_minus END,
            dating_method = CASE WHEN $sameSpan THEN events.dating_method END""".update.written
    val _ = sql"DELETE FROM event_datings WHERE event_id = $id".update.written
    val _ = sql"DELETE FROM event_edges WHERE src_id = $id OR dst_id = $id".update.written
    val _ = sql"DELETE FROM event_participants WHERE event_id = $id".update.written
    in.datings.foreach { d =>
      val _ =
        sql"""INSERT INTO event_datings (event_id, citekey, not_before, begin_by, end_from, not_after,
                                       method, note)
            VALUES ($id, ${d.citekey}, ${d.timeSpan.notBefore}, ${d.timeSpan.beginBy},
                    ${d.timeSpan.endFrom}, ${d.timeSpan.notAfter}, ${d.method}, ${d.note})
            ON CONFLICT (event_id, citekey) DO UPDATE SET
              not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by,
              end_from = EXCLUDED.end_from, not_after = EXCLUDED.not_after,
              method = EXCLUDED.method, note = EXCLUDED.note""".update.written
    }
    in.edges.foreach { eg =>
      val _ =
        sql"""INSERT INTO event_edges (src_id, dst_id, kind, citekey, note)
            VALUES (${eg.srcId}, ${eg.dstId}, ${eg.kind}, ${eg.citekey}, ${eg.note})
            ON CONFLICT (src_id, dst_id, kind) DO UPDATE SET
              citekey = EXCLUDED.citekey, note = EXCLUDED.note""".update.written
    }
    in.participants.foreach { p =>
      val _ =
        sql"""INSERT INTO event_participants (event_id, actor, role, citekey)
            VALUES ($id, ${p.actor}, ${p.role}, ${p.citekey})
            ON CONFLICT (event_id, actor, role) DO UPDATE SET citekey = EXCLUDED.citekey""".update.written
    }
    stamped(id)
    Right(())

  def patch(id: Event.Id, p: Event.Patch)(using WriteTx): Either[Problems, Unit] =
    p.label.foreach(v => sql"UPDATE events SET label = $v WHERE id = $id".update.written)
    p.kind.foreach(v => sql"UPDATE events SET kind = $v WHERE id = $id".update.written)
    p.historicity.foreach(v => sql"UPDATE events SET historicity = $v WHERE id = $id".update.written)
    p.placeId.foreach(v => sql"UPDATE events SET place_id = $v WHERE id = $id".update.written)
    p.parentId.foreach(v => sql"UPDATE events SET parent_id = $v WHERE id = $id".update.written)
    p.description.map(Event.Patch.Change.kept).foreach { v =>
      val _ = sql"UPDATE events SET description = $v WHERE id = $id".update.written
    }
    p.citekey.foreach(v => sql"UPDATE events SET citekey = $v WHERE id = $id".update.written)
    p.scale.map(Event.Patch.Change.kept).foreach { v =>
      val _ = sql"UPDATE events SET scale = $v WHERE id = $id".update.written
    }
    p.wikidata.map(Event.Patch.Change.kept).foreach { v =>
      val _ = sql"UPDATE events SET wikidata = $v WHERE id = $id".update.written
    }
    p.geometry.map(Event.Patch.Change.kept).foreach { g =>
      val _ =
        sql"""UPDATE events SET geom = CASE WHEN $g::text IS NULL THEN NULL
            ELSE ST_SetSRID(ST_GeomFromGeoJSON($g::text), 4326) END WHERE id = $id""".update.written
    }
    p.timeSpan.foreach { ts =>
      val _ =
        sql"""UPDATE events SET not_before = ${ts.notBefore}, begin_by = ${ts.beginBy},
            end_from = ${ts.endFrom}, not_after = ${ts.notAfter} WHERE id = $id""".update.written
      val _ =
        sql"UPDATE events SET central = NULL, plus_minus = NULL, dating_method = NULL WHERE id = $id".update.written
    }
    p.datings.foreach { dts =>
      val _ = sql"DELETE FROM event_datings WHERE event_id = $id".update.written
      dts.foreach { d =>
        val _ =
          sql"""INSERT INTO event_datings (event_id, citekey, not_before, begin_by, end_from, not_after,
                                       method, note)
                VALUES ($id, ${d.citekey}, ${d.timeSpan.notBefore}, ${d.timeSpan.beginBy},
                        ${d.timeSpan.endFrom}, ${d.timeSpan.notAfter}, ${d.method}, ${d.note})""".update.written
      }
    }
    p.edges.foreach { es =>
      val _ = sql"DELETE FROM event_edges WHERE src_id = $id OR dst_id = $id".update.written
      es.foreach { eg =>
        val _ =
          sql"""INSERT INTO event_edges (src_id, dst_id, kind, citekey, note)
              VALUES (${eg.srcId}, ${eg.dstId}, ${eg.kind}, ${eg.citekey}, ${eg.note})""".update.written
      }
    }
    p.participants.foreach { ps =>
      val _ = sql"DELETE FROM event_participants WHERE event_id = $id".update.written
      ps.foreach { pp =>
        val _ =
          sql"""INSERT INTO event_participants (event_id, actor, role, citekey)
              VALUES ($id, ${pp.actor}, ${pp.role}, ${pp.citekey})""".update.written
      }
    }
    stamped(id)
    Right(())

  def rename(from: Event.Id, to: Event.Id)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM event_aliases WHERE alias = $to".update.written
    val _ = sql"UPDATE events SET id = $to WHERE id = $from".update.written
    val _ =
      sql"""UPDATE attestations SET target_id = $to
            WHERE target_type = ${Attestation.TargetType.Event.wire} AND target_id = $from""".update.written
    val _ =
      sql"""UPDATE asset_links SET target_id = $to
            WHERE target_type = ${AssetLinkTarget.Event.wire} AND target_id = $from""".update.written
    val _ =
      sql"""INSERT INTO event_aliases (alias, event_id) VALUES ($from, $to)
            ON CONFLICT (alias) DO UPDATE SET event_id = EXCLUDED.event_id""".update.written
    stamped(to)
    Right(())

  def delete(id: Event.Id)(using WriteTx): Either[Problems, Boolean] =
    Right(sql"DELETE FROM events WHERE id = $id".update.written > 0)

  def storedCatalogues(using ReadTx): Either[Problems, Vector[(Event.Catalogue, Event.CatalogueListing.Records)]] =
    sql"""SELECT p.provider, coalesce(c.n, 0)
          FROM (SELECT provider FROM event_catalogue UNION SELECT provider FROM event_import_parts) p
          LEFT JOIN (SELECT provider, count(*)::bigint AS n FROM event_catalogue GROUP BY provider) c USING (provider)
          ORDER BY p.provider COLLATE "C""""
      .query[(String, Long)]
      .rows
      .map(_.map((provider, n) => Event.Catalogue.lifted(provider) -> Event.CatalogueListing.Records.counted(n)))

  def upstreamOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.CatalogueRecord]] =
    for
      catalogue <- sql"SELECT catalogue FROM events WHERE id = $id"
        .query[Option[Event.Catalogue]]
        .rows
        .map(_.headOption.flatten)
      rows <- catalogue match
        case None        => Right(Vector.empty)
        case Some(owned) =>
          sql"""SELECT provider, provider_id, record::text FROM event_catalogue
                WHERE event_id = $id AND provider = $owned ORDER BY provider_id COLLATE "C""""
            .query[(Event.Catalogue, Event.CatalogueRecord.ProviderId, String)]
            .rows
      owner = catalogue.flatMap(owned =>
        Event.CatalogueRecord.owner(
          id,
          owned,
          rows.map((provider, providerId, _) => Event.CatalogueRecord.Key(provider, providerId))
        )
      )
      record <- owner.flatMap(key =>
        rows.find((provider, providerId, _) => Event.CatalogueRecord.Key(provider, providerId) == key)
      ) match
        case None                 => Right(None)
        case Some((_, _, stored)) =>
          CatalogueRecordJson
            .read(stored)
            .map(Some(_))
            .toRight(
              NonEmptyVector.one(
                DatabaseProblem.Unreadable(table = Schema.Table("event_catalogue"), column = Schema.Column("record"))
              )
            )
    yield record

  def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]] =
    sql"""SELECT $correctionCols, NULL::text FROM corrections c
          WHERE c.target_kind = $eventTarget AND c.target_id = $id
          ORDER BY c.field COLLATE "C", c.id"""
      .query[EventCorrectionRow.Tuple]
      .rows
      .flatMap(EventCorrectionRow.corrections)

  def writeCorrections(
      id: Event.Id,
      writes: Vector[Event.Correction.Write],
      upstream: Event.Catalogue,
      at: Event.Correction.CreatedAt
  )(using WriteTx, Creator): Either[Problems, Unit] =
    val creator = summon[Creator]
    @tailrec
    def loop(rest: List[Event.Correction.Write]): Either[Problems, Unit] =
      rest match
        case Nil                                        => Right(())
        case Event.Correction.Write.Drop(field) :: tail =>
          val _ =
            sql"""DELETE FROM corrections
                  WHERE target_kind = $eventTarget AND target_id = $id AND field = ${field.wire}""".update.written
          loop(tail)
        case Event.Correction.Write.Upsert(value, upstreamValue) :: tail =>
          val written =
            for
              stated <- CorrectionJson.written(value)
              catalogued <- CorrectionJson.written(upstreamValue)
            yield sql"""INSERT INTO corrections (target_kind, target_id, field, value, upstream, upstream_value,
                                                 creator, created_at)
                        VALUES ($eventTarget, $id, ${value.field.wire}, $stated::jsonb, $upstream,
                                $catalogued::jsonb, ${StoredCreator.column(creator)}, $at::timestamptz)
                        ON CONFLICT (target_kind, target_id, field) DO UPDATE SET value = EXCLUDED.value,
                          upstream = EXCLUDED.upstream, upstream_value = EXCLUDED.upstream_value,
                          upstream_now = NULL, status = ${Event.Correction.Status.Active.wire},
                          updated_at = now(), checked_at = NULL""".update.written
          written match
            case Left(problems) => Left(problems)
            case Right(_)       => loop(tail)
    loop(writes.toList).map(_ => stamped(id))

  def conflicts(using ReadTx): Either[Problems, Vector[Event.Correction]] =
    sql"""SELECT $correctionCols, NULL::text FROM corrections c
          WHERE c.target_kind = $eventTarget AND c.status = ${Event.Correction.Status.Conflict.wire}
          ORDER BY c.target_id COLLATE "C", c.field COLLATE "C", c.id"""
      .query[EventCorrectionRow.Tuple]
      .rows
      .flatMap(EventCorrectionRow.corrections)

  def known(ids: Set[Event.Id], uids: Set[EntityId[Record]])(using
      ReadTx
  ): Either[Problems, Map[Event.Id, Event.Labelled]] =
    if ids.isEmpty && uids.isEmpty then Right(Map.empty)
    else
      val asked = ids.toVector
      val identified = uids.toVector
      sql"""SELECT id, label, uid FROM events
            WHERE id = ANY($asked::text[])
               OR id IN (SELECT event_id FROM event_aliases WHERE alias = ANY($asked::text[]))
               OR uid = ANY($identified::uuid[])
            ORDER BY id COLLATE "C""""
        .query[(Event.Id, Event.Label, EntityId[Record])]
        .rows
        .map(_.map((id, label, uid) => id -> Event.Labelled(label, Some(uid))).toMap)

  def aliases(using ReadTx): Either[Problems, Map[Event.Id, Event.Id]] =
    sql"SELECT alias, event_id FROM event_aliases ORDER BY alias COLLATE \"C\""
      .query[(Event.Id, Event.Id)]
      .rows
      .map(_.toMap)

  private def contains(raw: String): String = "%" + escapeLike(raw.trim) + "%"

  private def escapeLike(raw: String): String =
    raw.flatMap {
      case '\\' => "\\\\"
      case '%'  => "\\%"
      case '_'  => "\\_"
      case c    => c.toString
    }
