package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.catalogue.places.stored.{LangText, SummaryRow}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Carried
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

private[places] object PlaceWriteQueries:
  import PostgresPlaceRepository.*

  private def one(problem: Place.Problem): Problems = NonEmptyVector.one(problem)

  type FindingId = FindingId.T
  object FindingId extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): FindingId = carry(raw)

  final private case class Row(
      label: Place.Label,
      kind: Place.Kind,
      start: Option[Year],
      end: Option[Year],
      lat: Option[Double],
      lon: Option[Double],
      hasShape: Boolean
  )

  private type rowTuple =
    ((Place.Label, Place.Kind, Option[Year], Option[Year]), (Option[Double], Option[Double], Boolean))
  private def rowFromTuple(tuple: rowTuple): Row =
    Row(
      label = tuple._1._1,
      kind = tuple._1._2,
      start = tuple._1._3,
      end = tuple._1._4,
      lat = tuple._2._1,
      lon = tuple._2._2,
      hasShape = tuple._2._3
    )

  final private case class ResetRow(
      sourceKind: Place.Kind,
      sourcePeriod: Place.Malformed,
      sourceStartUnknown: Boolean,
      hadPoint: Boolean,
      sourceGeom: Option[Place.Geometry]
  )

  private type resetRowTuple = ((Place.Kind, Place.Malformed, Boolean), (Boolean, Option[Place.Geometry]))
  private def resetRowFromTuple(tuple: resetRowTuple): ResetRow =
    ResetRow(
      sourceKind = tuple._1._1,
      sourcePeriod = tuple._1._2,
      sourceStartUnknown = tuple._1._3,
      hadPoint = tuple._2._1,
      sourceGeom = tuple._2._2
    )

  private def rowOf(id: Place.Id)(using ReadTx): Either[Problems, Option[Row]] =
    sql"""SELECT p.label, p.kind, $startCol, $endCol,
                 CASE WHEN GeometryType(p.geom) = 'POINT' THEN ST_Y(p.geom) END,
                 CASE WHEN GeometryType(p.geom) = 'POINT' THEN ST_X(p.geom) END,
                 coalesce(GeometryType(p.geom) <> 'POINT', false)
          FROM places p WHERE p.id = $id"""
      .query[rowTuple]
      .rows
      .map(_.map(rowFromTuple))
      .map(_.headOption)

  private def labelOf(id: Place.Id)(using ReadTx): Either[Problems, Place.Label] =
    sql"SELECT label FROM places WHERE id = $id"
      .query[Place.Label]
      .rows
      .flatMap(_.headOption.toRight(one(Place.Problem.Missing(id))))

  def linkedFindings(id: Place.Id)(using ReadTx): Either[Problems, Vector[String]] =
    sql"SELECT finding_id FROM finding_places WHERE place_id = $id".query[String].rows

  private def stillLocated(ids: Vector[FindingId])(using ReadTx): Either[Problems, Int] =
    sql"""SELECT count(*)::int FROM unnest($ids::text[]) AS f(id)
          WHERE NOT EXISTS (SELECT 1 FROM finding_places fp WHERE fp.finding_id = f.id)"""
      .query[Int]
      .rows
      .map(_.headOption.getOrElse(0))

  def summaryOf(id: Place.Id)(using ReadTx): Either[Problems, Option[Place.Summary]] =
    sql"SELECT $summaryCols FROM places p WHERE p.id = $id"
      .query[SummaryRow.Tuple]
      .rows
      .map(_.map(SummaryRow.fromTuple))
      .map(_.headOption.map(PlaceQueries.summary))

  private def periodSql(lo: Option[Year], hi: Option[Year]): Frag =
    sql"int8range($lo::bigint, CASE WHEN $hi::bigint IS NULL THEN NULL ELSE $hi::bigint + 1 END, '[)')"

  private def periodOf(start: Option[Year], end: Option[Year]): Option[Place.Period] =
    if start.isEmpty && end.isEmpty then None
    else Some(Place.Period(start = start, end = end))

  def addPlace(in: Place.Add, mark: Option[Carried.Mark])(using
      WriteTx
  )(using creator: Creator): Either[Problems, Place.Summary] =
    for
      taken <- sql"SELECT 1 FROM places WHERE id = ${in.id}".query[Int].rows
      gone <- sql"SELECT 1 FROM place_removals WHERE id = ${in.id}".query[Int].rows
      alias <- sql"SELECT place_id FROM place_aliases WHERE alias = ${in.id}".query[Place.Id].rows
      result <-
        if taken.nonEmpty then Left(one(Place.Problem.Claimed(in.id, Place.Problem.Clash.Taken)))
        else if gone.nonEmpty then Left(one(Place.Problem.Claimed(in.id, Place.Problem.Clash.Removed)))
        else
          alias.headOption match
            case Some(owner) =>
              Left(
                one(
                  Place.Problem.Claimed(
                    in.id,
                    Place.Problem.Clash.OldKeyOf(owner = Place.Malformed.lifted(Place.Id.rawOf(owner)))
                  )
                )
              )
            case None => insertPlace(in, mark)
    yield result

  private def insertPlace(in: Place.Add, mark: Option[Carried.Mark])(using
      WriteTx
  )(using creator: Creator): Either[Problems, Place.Summary] =
    val geom = PlaceService.pointGeometry(in.point)
    val lo = in.period.flatMap(_.start)
    val hi = in.period.flatMap(_.end)
    val props = Place.Properties.lifted("""{"added":true}""")
    val _ =
      sql"""INSERT INTO places (id, label, kind, geom, period, source, properties, dataset, creator, created_at, uid, origin, updated_at)
            VALUES (${in.id}, ${in.label}, ${in.kind},
                    ST_SetSRID(ST_GeomFromGeoJSON(${Place.Geometry.rawOf(geom)}::text), 4326),
                    ${periodSql(lo = lo, hi = hi)}::int8range,
                    ${in.source}, $props::jsonb, 'local', ${StoredCreator.written(
          creator
        )}::jsonb, coalesce(${mark.map(_.updated)}::timestamptz, now()),
          coalesce(${mark.map(_.uid)}::uuid, uuidv7()),
          coalesce(${mark.map(_.origin)}::uuid, histmersion_instance_id()),
          coalesce(${mark.map(_.updated)}::timestamptz, now()))""".update.written
    val names =
      (Place.Name.Value.lifted(Place.Label.rawOf(in.label)) -> LangText.of(None)) +:
        in.names.map(n => n -> LangText.of(in.lang))
    val distinct = names.distinctBy((n, l) => (Place.Name.Value.rawOf(n).toLowerCase(Locale.ROOT), l))
    val _ = distinct.map { (n, l) =>
      sql"INSERT INTO place_names (place_id, name, lang) VALUES (${in.id}, $n, $l)".update.written
    }
    summaryOf(in.id).flatMap {
      case Some(found) => Right(found)
      case None        => Left(one(Place.Problem.Missing(in.id)))
    }

  def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      WriteTx
  ): Either[Problems, Place.NameChanged] =
    val stored = LangText.of(lang)
    for
      label <- labelOf(id)
      before <-
        sql"SELECT manual FROM place_names WHERE place_id = $id AND name = $name AND lang = $stored AND import_source = ''"
          .query[Boolean]
          .rows
          .map(_.headOption)
    yield
      if !before.contains(true) then
        val _ =
          sql"""INSERT INTO place_names (place_id, name, lang, manual) VALUES ($id, $name, $stored, true)
                ON CONFLICT (place_id, name, lang, import_source, import_ref) DO UPDATE SET manual = true""".update.written
      Place.NameChanged(
        placeId = id,
        label = label,
        name = name,
        lang = lang,
        added = Place.NameChanged.Added.Added,
        changed =
          if before.contains(true) then Place.NameChanged.Changed.Unchanged else Place.NameChanged.Changed.Changed,
        wasImported =
          if before.contains(false) then Place.NameChanged.WasImported.Imported else Place.NameChanged.WasImported.Local
      )

  def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      WriteTx
  ): Either[Problems, Place.NameChanged] =
    val stored = LangText.of(lang)
    for
      label <- labelOf(id)
      found <-
        sql"SELECT bool_or(manual) FROM place_names WHERE place_id = $id AND name = $name AND lang = $stored HAVING count(*) > 0"
          .query[Boolean]
          .rows
          .map(_.headOption)
      langs <- sql"""SELECT lang FROM place_names WHERE place_id = $id AND name = $name AND manual
                     ORDER BY lang COLLATE "C", import_source COLLATE "C", import_ref COLLATE "C""""
        .query[LangText]
        .rows
        .map(_.map(_.lang))
      result <- found match
        case None =>
          Left(one(Place.Problem.MissingName(id = id, label = label, name = name, lang = lang, langs = langs)))
        case Some(false) => Left(one(Place.Problem.NameByHand(name = name, id = id, label = label)))
        case Some(true)  =>
          val _ =
            sql"DELETE FROM place_names WHERE place_id = $id AND name = $name AND lang = $stored AND manual".update.written
          Right(
            Place.NameChanged(
              placeId = id,
              label = label,
              name = name,
              lang = lang,
              added = Place.NameChanged.Added.Kept,
              changed = Place.NameChanged.Changed.Changed,
              wasImported = Place.NameChanged.WasImported.Local
            )
          )
    yield result

  def setOverride(id: Place.Id, edit: Place.OverrideEdit, tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  )(using
      creator: Creator
  ): Either[Problems, Place.OverrideChanged] =
    for
      before <- rowOf(id)
      result <- before match
        case None      => Left(one(Place.Problem.Missing(id)))
        case Some(row) => setOverrideOn(id, row, edit, tolerance)
    yield result

  private def setOverrideOn(id: Place.Id, row: Row, edit: Place.OverrideEdit, tolerance: GazetteerService.ToleranceKm)(
      using WriteTx
  )(using Creator): Either[Problems, Place.OverrideChanged] =
    for
      had <- linkedFindings(id)
      _ <- applyEdit(id, row, edit)
      _ <- PostgresGazetteerRepository().materialisePlaces(Vector(id), tolerance)
      after <- rowOf(id)
      now <- linkedFindings(id)
      lost <- stillLocated(had.map(FindingId.lifted))
      changed <- after match
        case None    => Left(one(Place.Problem.Missing(id)))
        case Some(a) =>
          Right(
            Place.OverrideChanged(
              placeId = id,
              label = row.label,
              reset =
                if edit == Place.OverrideEdit.Reset then Place.OverrideChanged.Reset.Reset
                else Place.OverrideChanged.Reset.Set,
              kindBefore = row.kind,
              kindAfter = a.kind,
              periodBefore = periodOf(start = row.start, end = row.end),
              periodAfter = periodOf(start = a.start, end = a.end),
              findingsBefore = Place.OverrideChanged.Count.lifted(had.size),
              findingsAfter = Place.OverrideChanged.Count.lifted(now.size),
              unlocated = Place.OverrideChanged.Count.lifted(lost),
              latBefore = row.lat.map(v => Place.Lat.lifted(v)),
              lonBefore = row.lon.map(v => Place.Lon.lifted(v)),
              latAfter = a.lat.map(v => Place.Lat.lifted(v)),
              lonAfter = a.lon.map(v => Place.Lon.lifted(v))
            )
          )
    yield changed

  private def applyEdit(id: Place.Id, row: Row, edit: Place.OverrideEdit)(using
      WriteTx
  )(using creator: Creator): Either[Problems, Unit] =
    edit match
      case Place.OverrideEdit.Reset =>
        sql"""DELETE FROM place_overrides WHERE place_id = $id
              RETURNING source_kind, source_period::text, source_start_unknown,
                        point IS NOT NULL, ST_AsText(source_geom)"""
          .query[resetRowTuple]
          .rows
          .map(_.map(resetRowFromTuple))
          .flatMap(_.headOption match
            case None        => Left(one(Place.Problem.NoOverride(id = id, label = row.label)))
            case Some(reset) =>
              val k = reset.sourceKind
              val p = reset.sourcePeriod
              val su = reset.sourceStartUnknown
              val hadPoint = reset.hadPoint
              val srcGeom = reset.sourceGeom
              val _ =
                sql"""UPDATE places SET kind = $k, period = $p::int8range, start_unknown = $su,
                      geom = CASE WHEN $hadPoint THEN ST_GeomFromText($srcGeom::text, 4326) ELSE geom END
                      WHERE id = $id""".update.written
              Right(()))
      case Place.OverrideEdit.Put(kind, period, reason, point) if point.isDefined && row.hasShape =>
        Left(one(Place.Problem.PointOnly(id = id, label = row.label)))
      case Place.OverrideEdit.Put(kind, period, reason, point) =>
        val hasPeriod = period.isDefined
        val range = period.map((lo, hi) => periodSql(lo = lo, hi = hi))
        val hasLo = period.flatMap(_._1).isDefined
        val hasHi = period.flatMap(_._2).isDefined
        val lon = point.map(p => Place.Lon.rawOf(p.lon))
        val lat = point.map(p => Place.Lat.rawOf(p.lat))
        val rangeSql = range.getOrElse(sql"NULL::int8range")
        val _ =
          sql"""INSERT INTO place_overrides (place_id, kind, period, reason, source_kind, source_period,
                                             source_start_unknown, point, source_geom, creator)
                SELECT p.id, $kind::text, $rangeSql::int8range, $reason::text, p.kind, p.period, p.start_unknown,
                       CASE WHEN $lon::float8 IS NULL THEN NULL
                            ELSE ST_SetSRID(ST_MakePoint($lon::float8, $lat::float8), 4326) END,
                       CASE WHEN $lon::float8 IS NULL THEN NULL ELSE p.geom END,
                       ${StoredCreator.written(creator)}::jsonb
                FROM places p WHERE p.id = $id
                ON CONFLICT (place_id) DO UPDATE SET
                  kind = coalesce(EXCLUDED.kind, place_overrides.kind),
                  period = CASE WHEN NOT $hasPeriod THEN place_overrides.period
                                ELSE int8range(CASE WHEN $hasLo THEN lower(EXCLUDED.period) ELSE lower(place_overrides.period) END,
                                               CASE WHEN $hasHi THEN upper(EXCLUDED.period) ELSE upper(place_overrides.period) END,
                                               '[)') END,
                  reason = coalesce(EXCLUDED.reason, place_overrides.reason),
                  point = coalesce(EXCLUDED.point, place_overrides.point),
                  source_geom = CASE WHEN place_overrides.point IS NULL THEN EXCLUDED.source_geom
                                     ELSE place_overrides.source_geom END,
                  updated_at = now()""".update.written
        val _ =
          sql"""UPDATE places p SET kind = coalesce(o.kind, p.kind), period = coalesce(o.period, p.period),
                  start_unknown = CASE WHEN o.period IS NULL THEN p.start_unknown ELSE false END,
                  geom = CASE WHEN o.point IS NOT NULL AND (p.geom IS NULL OR GeometryType(p.geom) = 'POINT')
                              THEN o.point ELSE p.geom END
                FROM place_overrides o WHERE o.place_id = p.id AND p.id = $id""".update.written
        Right(())

  def merge(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Place.Gone] =
    for
      fromLabel <- labelOf(from)
      intoLabel <- labelOf(into)
      result <-
        if from == into then
          Left(
            one(
              Place.Problem.Inconsistent(
                Vector(Place.Malformed.lifted("from"), Place.Malformed.lifted("into"))
              )
            )
          )
        else mergeOn(from = from, into = into, fromLabel = fromLabel, intoLabel = intoLabel)
    yield result

  private def mergeOn(from: Place.Id, into: Place.Id, fromLabel: Place.Label, intoLabel: Place.Label)(using
      WriteTx
  ): Either[Problems, Place.Gone] =
    for
      fromFindings <- linkedFindings(from)
      intoFindings <- linkedFindings(into)
      _ = sql"""INSERT INTO finding_places (finding_id, place_id)
                SELECT finding_id, $into FROM finding_places WHERE place_id = $from
                ON CONFLICT DO NOTHING""".update.written
      _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation, import_source, import_ref,
                                         import_version, item_class, item_geom, item_period)
                SELECT $into, scheme, external_id, relation, import_source, import_ref, import_version,
                       item_class, item_geom, item_period
                FROM place_links WHERE place_id = $from
                ON CONFLICT DO NOTHING""".update.written
      _ = sql"""INSERT INTO place_relations (child_id, parent_id, kind, period)
                SELECT child_id, $into, kind, period FROM place_relations
                WHERE parent_id = $from AND child_id <> $into
                ON CONFLICT DO NOTHING""".update.written
      _ = sql"UPDATE place_aliases SET place_id = $into WHERE place_id = $from".update.written
      _ = sql"DELETE FROM places WHERE id = $from".update.written
      _ = sql"""INSERT INTO place_aliases (alias, place_id) VALUES ($from, $into)
                ON CONFLICT (alias) DO UPDATE SET place_id = EXCLUDED.place_id""".update.written
      after <- linkedFindings(into)
      had = (fromFindings ++ intoFindings).distinct
      lost <- stillLocated(had.map(FindingId.lifted))
    yield Place.Gone(
      placeId = from,
      label = fromLabel,
      into = Some(into),
      intoLabel = Some(intoLabel),
      findingsBefore = Place.Gone.Count.lifted(had.size),
      findingsAfter = Place.Gone.Count.lifted(after.size),
      unlocated = Place.Gone.Count.lifted(lost)
    )

  def remove(
      id: Place.Id,
      reason: Option[Place.Override.Reason],
      referred: Vector[(Referrer.Label, Place.Problem.Reference)]
  )(using
      WriteTx
  ): Either[Problems, Place.Gone] =
    for
      label <- labelOf(id)
      childPlaces <- sql"SELECT count(*)::int FROM place_relations WHERE parent_id = $id".query[Int].rows
      manualNames <- sql"SELECT count(*)::int FROM place_names WHERE place_id = $id AND manual".query[Int].rows
      onlyPlace <- sql"""SELECT count(*)::int FROM finding_places fp WHERE fp.place_id = $id
                         AND NOT EXISTS (SELECT 1 FROM finding_places o WHERE o.finding_id = fp.finding_id AND o.place_id <> $id)"""
        .query[Int]
        .rows
      result <-
        val own = Vector(
          Referrer.Label.lifted("child-places") -> childPlaces.headOption.getOrElse(0),
          Referrer.Label.lifted("manual-names") -> manualNames.headOption.getOrElse(0),
          Referrer.Label.lifted("only-place-findings") -> onlyPlace.headOption.getOrElse(0)
        ).filter((_, count) => count > 0)
          .map((what, count) =>
            what -> Place.Problem.Reference(
              Place.Problem.Reference.What.lifted(Referrer.Label.rawOf(what)),
              Place.Problem.Reference.Count.lifted(count)
            )
          )
        val refs = referred ++ own
        if refs.nonEmpty then Left(one(Place.Problem.Referred(id = id, label = label, refs = refs.map(_._2))))
        else removeOn(id, label, reason)
    yield result

  private def removeOn(id: Place.Id, label: Place.Label, reason: Option[Place.Override.Reason])(using
      WriteTx
  ): Either[Problems, Place.Gone] =
    for
      had <- linkedFindings(id)
      _ = sql"""INSERT INTO place_removals (id, label, reason) VALUES ($id, $label, $reason::text)
                ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, reason = EXCLUDED.reason,
                  removed_at = now()""".update.written
      _ = sql"DELETE FROM places WHERE id = $id".update.written
      lost <- stillLocated(had.map(FindingId.lifted))
    yield Place.Gone(
      placeId = id,
      label = label,
      into = None,
      intoLabel = None,
      findingsBefore = Place.Gone.Count.lifted(had.size),
      findingsAfter = Place.Gone.Count.lifted(0),
      unlocated = Place.Gone.Count.lifted(lost)
    )

  def rename(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Unit] =
    for
      present <- sql"SELECT id FROM places WHERE id = $from OR id = $to".query[Place.Id].rows
      alias <- sql"SELECT place_id FROM place_aliases WHERE alias = $to".query[Place.Id].rows
      result <-
        if !present.contains(from) then Left(one(Place.Problem.Missing(from)))
        else if present.contains(to) then Left(one(Place.Problem.AlreadyExists(to)))
        else
          alias.find(_ != from) match
            case Some(owner) => Left(one(Place.Problem.Aliased(id = to, aliasOf = owner)))
            case None        =>
              val _ = sql"DELETE FROM place_aliases WHERE alias = $to".update.written
              val _ = sql"UPDATE places SET id = $to WHERE id = $from".update.written
              val _ = sql"""INSERT INTO place_aliases (alias, place_id) VALUES ($from, $to)
                            ON CONFLICT (alias) DO UPDATE SET place_id = EXCLUDED.place_id""".update.written
              Right(())
    yield result
