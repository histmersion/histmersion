package com.histmersion.domain.catalogue.periods.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.catalogue.periods.{Dataset, HistoricalPeriod, PresetRegion, StoredPeriod}
import com.histmersion.domain.kernel.time.Period
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb.given

final case class PeriodRow(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: Period,
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    preset: Option[PresetRegion.Wire],
    dataset: Dataset.Wire
) derives DbCodec:
  def stored: Either[MalformedPeriodRow, StoredPeriod] =
    for
      presetRegion <- preset match
        case None         => Right(None)
        case Some(stored) => PresetRegion.fromWire(stored).map(Some(_)).toRight(MalformedPeriodRow.UnknownPreset)
      dataset <- Dataset.fromWire(dataset).toRight(MalformedPeriodRow.UnknownDataset)
    yield StoredPeriod(
      HistoricalPeriod(
        id = id,
        label = label,
        authority = authority,
        period = period,
        region = region,
        parentId = parentId,
        preset = presetRegion
      ),
      dataset
    )

object PeriodRow:
  def columns: Frag = sql"id, label, authority, period, region, parent_id, preset, dataset"

  def selected: Frag = sql"SELECT $columns FROM periods"
