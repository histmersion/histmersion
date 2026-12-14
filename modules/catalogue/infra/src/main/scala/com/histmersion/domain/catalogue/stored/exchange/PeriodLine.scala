package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.periods.{Dataset, HistoricalPeriod, StoredPeriod}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried, Kind, Span}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class PeriodLine(
    uid: Id[Record],
    origin: Id[Origin],
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: Option[PeriodLine.Range],
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model(line: Bundle.File.Lines): Either[Problems, StoredPeriod] =
    for
      span <- Span.from(start = period.flatMap(_.start), end = period.flatMap(_.end))
      by <- creator.fold[Option[Creator]](Some(Creator.unrecorded))(_.creator).toRight(PeriodLine.invalid(line))
    yield StoredPeriod(
      this
        .into[HistoricalPeriod]
        .withFieldConst(_.period, span)
        .withFieldConst(_.preset, None)
        .transform,
      Dataset.Local,
      Some(Carried.Mark(uid, origin, updatedAt, by))
    )

object PeriodLine:
  private def invalid(line: Bundle.File.Lines): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Period.entry, line))
  final case class Range(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec

  def of(stored: StoredPeriod): Either[Problems, PeriodLine] = stored.mark
    .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Period.entry, Bundle.File.Lines(1))))
    .map { mark =>
      stored.period
        .into[PeriodLine]
        .withFieldConst(_.uid, mark.uid)
        .withFieldConst(_.origin, mark.origin)
        .withFieldComputed(_.period, value => Some(Range(start = value.period.start, end = value.period.end)))
        .withFieldConst(_.updatedAt, mark.updated)
        .withFieldConst(_.rev, None)
        .withFieldConst(_.creator, Some(StoredCreator.of(mark.creator)))
        .transform
    }
