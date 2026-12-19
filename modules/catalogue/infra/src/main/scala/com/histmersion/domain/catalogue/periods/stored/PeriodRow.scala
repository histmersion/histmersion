package com.histmersion
package domain.catalogue.periods.stored

import domain.catalogue.periods.{Dataset, HistoricalPeriod, PresetRegion, StoredPeriod}
import kernel.boundary.db.PeriodDb
import util.data.exchange.Span

import com.augustnagro.magnum.{sql, Frag}

final case class PeriodRow(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: String,
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    preset: Option[PresetRegion.Wire],
    dataset: Dataset.Wire
):
  def stored: Either[MalformedPeriodRow, StoredPeriod] =
    for
      bounds <- PeriodDb
        .bounds(period)
        .toRight(
          if PeriodDb.outsideHistory(period) then MalformedPeriodRow.UncorrectedPeriod
          else MalformedPeriodRow.UnknownPeriod
        )
      span <- Span.from(start = bounds._1, end = bounds._2).left.map(_ => MalformedPeriodRow.UnknownPeriod)
      presetRegion <- preset match
        case None         => Right(None)
        case Some(stored) => PresetRegion.fromWire(stored).map(Some(_)).toRight(MalformedPeriodRow.UnknownPreset)
      dataset <- Dataset.fromWire(dataset).toRight(MalformedPeriodRow.UnknownDataset)
    yield StoredPeriod(
      HistoricalPeriod(
        id = id,
        label = label,
        authority = authority,
        period = span,
        region = region,
        parentId = parentId,
        preset = presetRegion
      ),
      dataset
    )

object PeriodRow:
  type Tuple = (
      (HistoricalPeriod.Id, HistoricalPeriod.Label, Option[HistoricalPeriod.Authority], String),
      (Option[HistoricalPeriod.Region], Option[HistoricalPeriod.Id], Option[PresetRegion.Wire], Dataset.Wire)
  )
  def fromTuple(tuple: Tuple): PeriodRow =
    PeriodRow(
      id = tuple._1._1,
      label = tuple._1._2,
      authority = tuple._1._3,
      period = tuple._1._4,
      region = tuple._2._1,
      parentId = tuple._2._2,
      preset = tuple._2._3,
      dataset = tuple._2._4
    )
  def columns: Frag = sql"id, label, authority, period::text, region, parent_id, preset, dataset"

  def selected: Frag = sql"SELECT $columns FROM periods"
