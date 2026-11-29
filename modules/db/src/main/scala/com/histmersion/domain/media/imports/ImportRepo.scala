package com.histmersion
package domain.media.imports
import com.histmersion.domain.catalogue.{Event as CatalogueEvent, Place as CataloguePlace}
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.domain.media.assets.PictureTarget
import com.histmersion.domain.catalogue.places.ExternalIds
import com.histmersion.domain.catalogue.places.Wikidata

import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.util.database.given
import com.histmersion.util.database.literal
import com.augustnagro.magnum.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.media.assets.MediaItemRow
import com.histmersion.domain.DeepTime
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@atBoundary(BoundaryKind.Sql, "reads and writes the import tables and their row codecs")
private[imports] object ImportRepo:
  type Category = Category.T
  object Category extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type NameKey = NameKey.T
  object NameKey extends Newtype[String, Pure]
  enum Places derives CanEqual:
    case WithPlaces, WithoutPlaces
  object Places extends TwoCases[Places]:
    extension (places: Places) def places: Boolean = places == WithPlaces
  enum PleiadesOnly derives CanEqual:
    case PleiadesOnly, AnyGazetteer
  object PleiadesOnly extends TwoCases[PleiadesOnly]:
    extension (pleiadesOnly: PleiadesOnly) def pleiadesOnly: Boolean = pleiadesOnly == PleiadesOnly
  enum Refresh derives CanEqual:
    case Refresh, Reuse
  object Refresh extends TwoCases[Refresh]:
    extension (refresh: Refresh) def refresh: Boolean = refresh == Refresh
  type Since = Since.T
  object Since extends Newtype[Long, Pure]

  val Place: Target.TargetType = PictureTarget.Place.wire
  val Event: Target.TargetType = PictureTarget.Event.wire

  private val QidRe = "^Q[1-9][0-9]*$"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def placeQid(id: domain.catalogue.Place.Id)(using DbCon): Option[Target.Qid] =
    sql"""SELECT external_id FROM place_links
          WHERE place_id = $id AND scheme = 'wikidata' AND external_id ~ $QidRe
          ORDER BY (relation = 'exact_match') DESC, external_id LIMIT 1"""
      .query[Target.Qid]
      .run()
      .headOption
      .orElse(Wikidata.qidOfPlaceId(id).map(q => Target.Qid(q.value)))

  @tolerated(LintRule.TotalOrder, "LIMIT 1 over place_links of one place and scheme: external_id completes the key")
  @tolerated(LintRule.TotalOrder, "used holds one row per place: DISTINCT ON (qid) settled by place_id")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def placeCandidates(
      provider: MediaItemRow.Provider,
      since: Option[Since],
      everyOne: Boolean = false
  ): Frag =
    sql"""WITH used AS (
          SELECT fp.place_id, count(*) AS n, count(DISTINCT f.citekey) AS s
          FROM finding_places fp JOIN findings f ON f.id = fp.finding_id GROUP BY fp.place_id),
        cand AS (
          SELECT DISTINCT ON (l.qid) l.qid, u.place_id, p.label, u.n, u.s, p.kind
          FROM used u
          JOIN places p ON p.id = u.place_id
          CROSS JOIN LATERAL (
            SELECT pl.external_id AS qid FROM place_links pl
            WHERE pl.place_id = u.place_id AND pl.scheme = 'wikidata' AND pl.external_id ~ $QidRe
            ORDER BY (pl.relation = 'exact_match') DESC, pl.external_id LIMIT 1) l
          ORDER BY l.qid, u.s DESC, u.n DESC, u.place_id)
        SELECT c.place_id, c.qid, c.label, c.kind, c.s, c.n FROM cand c
        WHERE ${all(everyOne)} OR NOT EXISTS (SELECT 1 FROM media_checks k WHERE k.provider = $provider
                AND ((k.target_type = 'place' AND k.target_id = c.place_id) OR k.qid = c.qid)
                ${checkedSince(sql"k", since)})"""

  /** `true` (a refresh with no start: every one is asked again) or `false`, written in: the planner drops the
    * `NOT EXISTS` it guards when it is `true`.
    */
  private def all(everyOne: Boolean): Frag = if everyOne then sql"true" else sql"false"

  private def checkedSince(alias: Frag, since: Option[Since]): Frag =
    since.fold(sql"")(ms => sql"AND $alias.checked_at >= to_timestamp(${ms.literal}::double precision / 1000)")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def eventCandidates(
      provider: MediaItemRow.Provider,
      since: Option[Since],
      everyOne: Boolean = false
  ): Frag =
    sql"""SELECT e.id, e.wikidata, e.label FROM events e
        WHERE e.wikidata IS NOT NULL
          AND (${all(everyOne)} OR NOT EXISTS (SELECT 1 FROM media_checks c WHERE c.provider = $provider
                AND ((c.target_type = 'event' AND c.target_id = e.id) OR (c.target_type = 'event' AND c.qid = e.wikidata))
                ${checkedSince(sql"c", since)}))"""

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def targets(
      provider: MediaItemRow.Provider,
      place: Option[domain.catalogue.Place.Id],
      event: Option[domain.catalogue.Event.Id],
      limit: Limit,
      refresh: Refresh,
      since: Option[Since]
  )(using DbCon): Either[Problem, List[Target]] =
    (
      place.flatMap(p => domain.catalogue.Place.Id.option(p.value.trim)),
      event.flatMap(e => domain.catalogue.Event.Id.option(e.value.trim))
    ) match
      case (Some(pid), _) =>
        sql"SELECT label FROM places WHERE id = $pid".query[Target.Label].run().headOption match
          case None        => Left(Problem.NotFound.Entity(Problem.TypeName.of(CataloguePlace.Id), Problem.Raw.of(pid)))
          case Some(label) =>
            placeQid(pid)
              .map(q => List(Target(Place, Target.Id(pid.value), q, label)))
              .toRight(Problem.Unclassified(Legacy.Text(s"place '${pid.value}' (${label.value}) has no Wikidata link")))
      case (None, Some(eid)) =>
        sql"SELECT label, wikidata FROM events WHERE id = $eid"
          .query[(Target.Label, Option[Target.Qid])]
          .run()
          .headOption match
          case None => Left(Problem.NotFound.Entity(Problem.TypeName.of(CatalogueEvent.Id), Problem.Raw.of(eid)))
          case Some((label, Some(q))) => Right(List(Target(Event, Target.Id(eid.value), q, label)))
          case Some((label, None))    =>
            Left(
              Problem.Unclassified(
                Legacy.Text(
                  s"event '${eid.value}' (${label.value}) has no Wikidata item — set one with `histmersion events patch ${eid.value} --wikidata Q…`"
                )
              )
            )
      case (None, None) =>
        val n = limit.value.max(1)
        // a refresh without a job's start re-asks every one. Not as "not since now" by this
        // process's clock (#1567): that is whole milliseconds, a check is stamped with the
        // database's microseconds, so a check made in the same millisecond counted as newer
        val asOf = if refresh.refresh then since else None
        val everyOne = refresh.refresh && since.isEmpty
        val events = sql"${eventCandidates(provider, asOf, everyOne)} ORDER BY e.id LIMIT ${n.literal}"
          .query[(Target.Id, Target.Qid, Target.Label)]
          .run()
          .toList
          .map((id, q, l) => Target(Event, id, q, l))
        val rest = n - events.size
        val places =
          if rest <= 0 then Nil
          else
            sql"${placeCandidates(provider, asOf, everyOne)} ORDER BY (c.kind IN ('site', 'feature')) DESC, c.s DESC, c.n DESC, c.place_id LIMIT ${rest.literal}"
              .query[(Target.Id, Target.Qid, Target.Label, Option[String], Long, Long)]
              .run()
              .toList
              .map((id, q, l, _, _, _) => Target(Place, id, q, l))
        Right(events ++ places)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def pending(provider: MediaItemRow.Provider, since: Option[Since])(using DbCon): RowCount =
    val e =
      sql"SELECT count(*)::int FROM (${eventCandidates(provider, since)}) x".query[Int].run().head
    val p =
      sql"SELECT count(*)::int FROM (${placeCandidates(provider, since)}) x".query[Int].run().head
    RowCount(e + p)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def mapPlaces(
      check: MediaItemRow.Provider,
      since: Option[Since],
      everyOne: Boolean,
      pleiadesOnly: Boolean
  ): Frag =
    sql"""WITH used AS (
          SELECT fp.place_id, count(*) AS n, count(DISTINCT f.citekey) AS s
          FROM finding_places fp JOIN findings f ON f.id = fp.finding_id GROUP BY fp.place_id)
        SELECT u.place_id, p.label, p.kind, u.s, u.n FROM used u JOIN places p ON p.id = u.place_id
        WHERE (${all(everyOne)} OR NOT EXISTS (SELECT 1 FROM media_checks k WHERE k.provider = $check
                AND k.target_type = 'place' AND k.target_id = u.place_id
                ${checkedSince(sql"k", since)}))
          ${if pleiadesOnly then sql"AND ($HasPleiades)" else sql""}"""

  private val HasPleiades =
    sql"""u.place_id ~ '^pleiades_[0-9]+$$' OR EXISTS (SELECT 1 FROM place_links l WHERE l.place_id = u.place_id
         AND l.scheme = 'pleiades' AND l.relation = 'exact_match' AND l.external_id ~ '^[0-9]+$$')"""

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def collectionTargets(
      check: MediaItemRow.Provider,
      places: Places,
      place: Option[domain.catalogue.Place.Id],
      event: Option[domain.catalogue.Event.Id],
      limit: Limit,
      refresh: Refresh,
      since: Option[Since],
      pleiadesOnly: PleiadesOnly
  )(using DbCon): Either[Problem, List[Target]] =
    val n = limit.value.max(1)
    val asOf = if refresh.refresh then since else None
    val everyOne = refresh.refresh && since.isEmpty
    (
      place.flatMap(p => domain.catalogue.Place.Id.option(p.value.trim)),
      event.flatMap(e => domain.catalogue.Event.Id.option(e.value.trim))
    ) match
      case (Some(pid), _) =>
        if !places.places then
          Left(Problem.Unclassified(Legacy.Text("this import is about events: name one with --event")))
        else
          sql"SELECT label FROM places WHERE id = $pid".query[Target.Label].run().headOption match
            case None => Left(Problem.NotFound.Entity(Problem.TypeName.of(CataloguePlace.Id), Problem.Raw.of(pid)))
            case Some(l) if pleiadesOnly.pleiadesOnly && pleiadesIdsIn(List(pid)).isEmpty =>
              Left(
                Problem.Unclassified(
                  Legacy.Text(
                    s"place '${pid.value}' (${l.value}) has no Pleiades id (its own, or an exact Pleiades link)"
                  )
                )
              )
            case Some(l) => Right(List(Target(Place, Target.Id(pid.value), Target.Qid(""), l)))
      case (None, Some(eid)) =>
        if places.places then
          Left(Problem.Unclassified(Legacy.Text("this import is about places: name one with --place")))
        else
          sql"SELECT label, wikidata FROM events WHERE id = $eid"
            .query[(Target.Label, Option[Target.Qid])]
            .run()
            .headOption match
            case None => Left(Problem.NotFound.Entity(Problem.TypeName.of(CatalogueEvent.Id), Problem.Raw.of(eid)))
            case Some((label, Some(q))) => Right(List(Target(Event, Target.Id(eid.value), q, label)))
            case Some((label, None))    =>
              Left(
                Problem.Unclassified(
                  Legacy.Text(
                    s"event '${eid.value}' (${label.value}) has no Wikidata item — set one with `histmersion events patch ${eid.value} --wikidata Q…`"
                  )
                )
              )
      case (None, None) =>
        if places.places then
          Right(
            sql"${mapPlaces(check, asOf, everyOne, pleiadesOnly.pleiadesOnly)} ORDER BY (p.kind IN ('site', 'feature')) DESC, u.s DESC, u.n DESC, u.place_id LIMIT ${n.literal}"
              .query[(Target.Id, Target.Label, Option[String], Long, Long)]
              .run()
              .toList
              .map((id, l, _, _, _) => Target(Place, id, Target.Qid(""), l))
          )
        else
          Right(
            sql"${eventCandidates(check, asOf, everyOne)} ORDER BY e.id LIMIT ${n.literal}"
              .query[(Target.Id, Target.Qid, Target.Label)]
              .run()
              .toList
              .map((id, q, l) => Target(Event, id, q, l))
          )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def collectionPending(check: MediaItemRow.Provider, places: Places, since: Option[Since], pleiadesOnly: PleiadesOnly)(
      using DbCon
  ): RowCount =
    val q = if places.places then mapPlaces(check, since, everyOne = false, pleiadesOnly.pleiadesOnly)
    else eventCandidates(check, since, everyOne = false)
    RowCount(sql"SELECT count(*)::int FROM ($q) x".query[Int].run().head)

  @tolerated(LintRule.TotalOrder, "LIMIT 1 over place_links of one place and scheme: external_id completes the key")
  def placeFacts(
      ids: List[domain.catalogue.Place.Id]
  )(using DbCon): Map[domain.catalogue.Place.Id, PlaceFacts] =
    if ids.isEmpty then Map.empty
    else
      sql"""SELECT p.id, p.label,
                 array(SELECT DISTINCT k FROM (
                     SELECT histmersion_place_key(p.label) AS k
                     UNION SELECT histmersion_place_key(n.name) FROM place_names n WHERE n.place_id = p.id) ks
                   WHERE k <> ''),
                 CASE WHEN NOT lower_inf(p.period) AND NOT upper_inf(p.period) THEN lower(p.period) ELSE fs.lo END,
                 CASE WHEN NOT lower_inf(p.period) AND NOT upper_inf(p.period) THEN upper(p.period) - 1 ELSE fs.hi END,
                 (SELECT pl.external_id FROM place_links pl WHERE pl.place_id = p.id AND pl.scheme = 'wikidata'
                    AND pl.relation = 'exact_match' ORDER BY pl.external_id LIMIT 1),
                 ST_Y(ST_PointOnSurface(p.geom)), ST_X(ST_PointOnSurface(p.geom))
          FROM places p
          LEFT JOIN LATERAL (
            SELECT min(lower(f.period)) AS lo, max(upper(f.period) - 1) AS hi
            FROM finding_places fp JOIN findings f ON f.id = fp.finding_id
            WHERE fp.place_id = p.id AND f.period IS NOT NULL AND NOT lower_inf(f.period) AND NOT upper_inf(f.period)) fs
            ON true
          WHERE p.id = ANY($ids::text[])"""
        .query[
          (
              String,
              PlaceFacts.Label,
              List[PlaceFacts.Keys],
              Option[DeepTime.SignedYear],
              Option[DeepTime.SignedYear],
              Option[PlaceFacts.Qid],
              Option[Latitude],
              Option[Longitude]
          )
        ]
        .run()
        .toList
        .map { (id, label, keys, lo, hi, q, lat, lon) =>
          domain.catalogue.Place.Id
            .applyUnsafe(id) -> PlaceFacts(PlaceFacts.Id(id), label, keys.toSet, lo.zip(hi), q, lat, lon)
        }
        .toMap

  def pleiadesIds(ids: List[domain.catalogue.Place.Id])(using
      DbCon
  ): Map[domain.catalogue.Place.Id, List[ExternalIds.ExternalId]] =
    if ids.isEmpty then Map.empty else pleiadesIdsIn(ids)

  private def pleiadesIdsIn(ids: List[domain.catalogue.Place.Id])(using
      DbCon
  ): Map[domain.catalogue.Place.Id, List[ExternalIds.ExternalId]] =
    val own =
      ids.flatMap(id => ExternalIds.ofPlaceId(id).filter(_._1 == ExternalIds.Pleiades).map(p => id -> List(p._2))).toMap
    val rest = ids.filterNot(own.contains)
    val linked =
      if rest.isEmpty then Map.empty
      else
        sql"""SELECT place_id, external_id FROM place_links WHERE place_id = ANY($rest::text[])
                  AND scheme = 'pleiades' AND relation = 'exact_match' AND external_id ~ '^[0-9]+$$'
                  ORDER BY place_id, external_id"""
          .query[(domain.catalogue.Place.Id, ExternalIds.ExternalId)]
          .run()
          .toList
          .groupMap(_._1)(_._2)
    own ++ linked

  def placeExternalIds(
      ids: List[domain.catalogue.Place.Id]
  )(using DbCon): Map[domain.catalogue.Place.Id, Set[(ExternalIds.Scheme, ExternalIds.ExternalId)]] =
    if ids.isEmpty then Map.empty
    else
      val linked =
        sql"""SELECT place_id, scheme, external_id FROM place_links WHERE place_id = ANY($ids::text[])
              AND relation = 'exact_match' AND scheme IN ('pleiades', 'geonames', 'wikidata')"""
          .query[(domain.catalogue.Place.Id, ExternalIds.Scheme, ExternalIds.ExternalId)]
          .run()
          .toList
      val fromLinks = linked.groupMap(_._1)(r => (r._2, r._3)).view.mapValues(_.toSet).toMap
      ids
        .map(id => id -> (fromLinks.getOrElse(id, Set.empty) ++ ExternalIds.ofPlaceId(id).toSet))
        .filter(_._2.nonEmpty)
        .toMap

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def mapPlacesWithIds(ids: List[(ExternalIds.Scheme, ExternalIds.ExternalId)])(using
      DbCon
  ): Map[(ExternalIds.Scheme, ExternalIds.ExternalId), List[PlaceFacts]] =
    val ws = ids
      .filter((s, e) => Set(ExternalIds.Pleiades, ExternalIds.GeoNames, ExternalIds.Wikidata)(s) && e.value.nonEmpty)
      .distinct
    if ws.isEmpty then Map.empty
    else
      val (schemes, exts) = (ws.map(_._1), ws.map(_._2))
      val ownIds = ws.map { (s, e) =>
        s match
          case ExternalIds.Wikidata => s"wikidata_${e.value.toLowerCase(java.util.Locale.ROOT)}" -> (s, e)
          case _                    => s"${s.value}_${e.value}" -> (s, e)
      }.toMap
      val owned = ownIds.keys.toList
      val linked = sql"""SELECT l.scheme, l.external_id, l.place_id FROM place_links l
            JOIN unnest($schemes::text[], $exts::text[]) AS w(s, e) ON l.scheme = w.s AND l.external_id = w.e
            WHERE l.relation = 'exact_match'
              AND EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = l.place_id)"""
        .query[(ExternalIds.Scheme, ExternalIds.ExternalId, domain.catalogue.Place.Id)]
        .run()
        .toList
        .map((s, e, p) => ((s, e), p))
      val self = sql"""SELECT p.id FROM places p WHERE p.id = ANY($owned::text[])
            AND EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = p.id)"""
        .query[domain.catalogue.Place.Id]
        .run()
        .toList
        .flatMap(id => ownIds.get(id.value).map(_ -> id))
      val hits = (linked ++ self).distinct
      val facts = placeFacts(hits.map(_._2).distinct)
      hits.groupMap(_._1)(_._2).view.mapValues(_.distinct.flatMap(facts.get)).toMap

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def mapPlacesNamed(keys: List[NameKey])(using DbCon): Map[NameKey, List[PlaceFacts]] =
    val ks = keys.filter(_.value.nonEmpty).distinct
    if ks.isEmpty then Map.empty
    else
      val hits =
        sql"""SELECT k, id FROM (
                SELECT histmersion_place_key(p.label) AS k, p.id FROM places p
                WHERE histmersion_place_key(p.label) = ANY($ks::text[])
                UNION SELECT histmersion_place_key(n.name), n.place_id FROM place_names n
                WHERE histmersion_place_key(n.name) = ANY($ks::text[])) x
              WHERE EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = x.id)"""
          .query[(NameKey, domain.catalogue.Place.Id)]
          .run()
          .toList
      val facts = placeFacts(hits.map(_._2).distinct)
      hits.groupMap(_._1)(_._2).view.mapValues(_.distinct.flatMap(facts.get)).toMap

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def commonsCategory(placeId: domain.catalogue.Place.Id, category: Category, qid: Target.Qid)(using
      DbCon
  ): Boolean =
    sql"""INSERT INTO place_links (place_id, scheme, external_id, relation, import_source, import_ref)
          VALUES ($placeId, 'commons', $category, 'see_also', 'media:wikidata', $qid)
          ON CONFLICT (place_id, scheme, external_id) DO NOTHING""".update.run() > 0

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def checked(
      provider: MediaItemRow.Provider,
      targetType: Target.TargetType,
      targetId: Target.Id,
      found: RowCount,
      qid: Option[Target.Qid]
  )(using
      DbCon
  ): Unit =
    val _ = sql"""INSERT INTO media_checks (provider, target_type, target_id, checked_at, found, qid)
          VALUES ($provider, $targetType, $targetId, clock_timestamp(), $found, $qid)
          ON CONFLICT (provider, target_type, target_id) DO UPDATE SET
            checked_at = EXCLUDED.checked_at, found = EXCLUDED.found,
            qid = coalesce(EXCLUDED.qid, media_checks.qid)""".update.run()
