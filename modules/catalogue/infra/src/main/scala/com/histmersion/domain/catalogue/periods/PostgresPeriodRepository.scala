package com.histmersion
package domain.catalogue.periods

import domain.catalogue.periods.stored.{MalformedPeriodRow, PeriodRow}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.diagnostics.Figure
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresPeriodRepository extends PeriodService.Repository:
  private val table = Schema.Table("periods")

  private def decoded(found: Vector[PeriodRow]): Either[Problems, Vector[StoredPeriod]] =
    MalformedPeriodRow.decoded(table, found.map(_.stored))

  def get(id: HistoricalPeriod.Id)(using ReadTx): Either[Problems, Option[HistoricalPeriod]] =
    sql"${PeriodRow.selected} WHERE id = $id"
      .query[PeriodRow.Tuple]
      .rows
      .map(_.map(PeriodRow.fromTuple))
      .flatMap(decoded)
      .map(_.headOption.map(_.period))

  def children(id: HistoricalPeriod.Id)(using ReadTx): Either[Problems, Vector[HistoricalPeriod]] =
    sql"${PeriodRow.selected} WHERE parent_id = $id ORDER BY lower(period) NULLS FIRST, label COLLATE \"C\", id COLLATE \"C\""
      .query[PeriodRow.Tuple]
      .rows
      .map(_.map(PeriodRow.fromTuple))
      .flatMap(decoded)
      .map(_.map(_.period))

  def search(asked: PeriodSearch)(using ReadTx): Either[Problems, Vector[HistoricalPeriod]] =
    val text = asked.text.flatMap(PeriodSearch.Text.like)
    val region = asked.region.flatMap(PeriodSearch.Region.trimmed)
    sql"""${PeriodRow.selected}
          WHERE ($text::text IS NULL OR label ILIKE $text ESCAPE '\\')
            AND ($region::text IS NULL OR lower(region) = lower($region))
            AND ((${asked.from}::bigint IS NULL AND ${asked.to}::bigint IS NULL)
                 OR period && int8range(${asked.from}::bigint, ${asked.to}::bigint, '[]'))
          ORDER BY lower(period) NULLS FIRST, label COLLATE "C", id COLLATE "C""""
      .query[PeriodRow.Tuple]
      .rows
      .map(_.map(PeriodRow.fromTuple))
      .flatMap(decoded)
      .map(_.map(_.period))

  def placement(ids: Vector[HistoricalPeriod.Id])(using
      ReadTx
  ): Either[Problems, Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]]] =
    if ids.isEmpty then Right(Map.empty)
    else
      sql"SELECT id, parent_id FROM periods WHERE id = ANY($ids::text[])"
        .query[(HistoricalPeriod.Id, Option[HistoricalPeriod.Id])]
        .rows
        .map(_.toMap)

  def figures(using ReadTx): Either[Problems, PeriodService.Figures] =
    sql"SELECT count(*), count(*) FILTER (WHERE preset IS NOT NULL) FROM periods"
      .query[(Figure.Count, Figure.Count)]
      .rows
      .map(
        _.headOption.fold(PeriodService.Figures(periods = Figure.Count(0L), presets = Figure.Count(0L)))(
          (periods, presets) => PeriodService.Figures(periods = periods, presets = presets)
        )
      )

  def presetCount(using ReadTx): Either[Problems, PeriodService.Count] =
    sql"SELECT count(*)::int FROM periods WHERE preset IS NOT NULL"
      .query[Int]
      .rows
      .map(counted => PeriodService.Count.counted(counted.headOption.getOrElse(0)))

  def write(rows: Vector[StoredPeriod], at: PeriodService.Time)(using
      WriteTx
  )(using creator: Creator): Either[Problems, PeriodService.Count] =
    val _ = rows.map { row =>
      sql"""INSERT INTO periods (id, label, authority, period, region, parent_id, dataset, preset, creator, created_at, uid, origin, updated_at)
            VALUES (${row.period.id}, ${row.period.label}, ${row.period.authority}, ${PeriodDb.text(
          start = row.period.period.start,
          end = row.period.period.end
        )}::int8range,
                    ${row.period.region}, ${row.period.parentId}, ${Dataset.wire(row.dataset)},
                    ${row.period.preset.map(_.wire)}, ${StoredCreator.column(creator)}, $at::timestamptz,
                    coalesce(${row.mark.map(_.uid)}::uuid, uuidv7()),
                    coalesce(${row.mark.map(_.origin)}::uuid, histmersion_instance_id()), $at::timestamptz)
            ON CONFLICT (id) DO UPDATE SET
              label = EXCLUDED.label, authority = EXCLUDED.authority, period = EXCLUDED.period,
              region = EXCLUDED.region, parent_id = EXCLUDED.parent_id, dataset = EXCLUDED.dataset,
              preset = coalesce(EXCLUDED.preset, periods.preset), updated_at = EXCLUDED.updated_at""".update.written
    }
    Right(PeriodService.Count.of(rows))

  def retainPresets(ids: Vector[HistoricalPeriod.Id])(using WriteTx): Either[Problems, PeriodService.Count] =
    val updated =
      sql"UPDATE periods SET preset = NULL WHERE preset IS NOT NULL AND NOT (id = ANY($ids::text[]))".update.written
    Right(PeriodService.Count.counted(updated))

  def deleteSeedExcept(ids: Vector[HistoricalPeriod.Id])(using WriteTx): Either[Problems, PeriodService.Count] =
    val seed = Dataset.wire(Dataset.Seed)
    val gone =
      sql"SELECT id FROM periods WHERE dataset = $seed AND NOT (id = ANY($ids::text[]))"
        .query[HistoricalPeriod.Id]
        .rows
    gone match
      case Left(problems) => Left(problems)
      case Right(goneIds) =>
        val _ = sql"UPDATE periods SET parent_id = NULL WHERE parent_id = ANY($goneIds::text[])".update.written
        val _ = sql"DELETE FROM periods WHERE dataset = $seed AND NOT (id = ANY($ids::text[]))".update.written
        Right(PeriodService.Count.of(goneIds))

  def seedVersion(name: PeriodService.SeedName)(using ReadTx): Either[Problems, Option[PeriodService.SeedVersion]] =
    sql"SELECT version FROM seed_versions WHERE name = $name"
      .query[PeriodService.SeedVersion]
      .rows
      .map(_.headOption)

  def setSeedVersion(name: PeriodService.SeedName, version: PeriodService.SeedVersion)(using
      WriteTx
  ): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO seed_versions (name, version) VALUES ($name, $version)
                  ON CONFLICT (name) DO UPDATE SET version = EXCLUDED.version, applied_at = now()""".update.written
    Right(())
