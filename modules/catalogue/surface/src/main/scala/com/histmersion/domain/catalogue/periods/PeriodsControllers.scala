package com.histmersion
package domain.catalogue.periods

import api.catalogue.periods.{
  Dataset as WireDataset,
  HistoricalPeriod as WirePeriod,
  PeriodsOperations,
  PresetRegion as WirePreset
}
import api.kernel.time.Year as WireYear
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

import java.util.Locale

final class PeriodsControllers(
    periods: PeriodService,
    sources: PeriodsSources,
    bounds: PeriodoDataset.Bounds
):
  import PeriodsControllers.*

  def search(
      query: Option[PeriodsOperations.Query],
      region: Option[PeriodsOperations.Region],
      from: Option[WireYear],
      to: Option[WireYear]
  )(using granted: Granted.CatalogueRead): Either[Problems, Vector[WirePeriod]] =
    for
      fromYear <- bound("from", from)
      toYear <- bound("to", to)
      asked = PeriodSearch(
        text = query.map(value => PeriodSearch.Text.lift.carried(value)),
        region = region.map(value => PeriodSearch.Region.lift.carried(value)),
        from = fromYear,
        to = toYear
      )
      found <- periods.search(asked)
      converted <- wired(found)
    yield converted

  def show(id: WirePeriod.Id)(using granted: Granted.CatalogueRead): Either[Problems, WirePeriod.Detail] =
    val asked = HistoricalPeriod.Id.lift.carried(id)
    for
      found <- periods.get(asked)
      parent <- found.parentId match
        case Some(parentId) => periods.get(parentId).map(Some(_))
        case None           => Right(None)
      children <- periods.children(asked)
      converted <- wire(found)
      parentWire <- parent match
        case None        => Right(None)
        case Some(value) => wire(value).map(Some(_))
      childrenWire <- wired(children)
    yield WirePeriod.Detail(converted, parentWire, childrenWire)

  def applySeed(replace: Option[PeriodsOperations.Replace])(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePeriod.ImportResult] =
    for
      document <- sources.seedDocument()
      dataset <- PeriodoDataset.parse(document, bounds)
      written <- write(dataset, Dataset.Seed)
      _ <- periods.retainPresets(dataset.presets.keys.toVector.map(key => HistoricalPeriod.Id.lifted(key.shown)))
      removed <-
        if replace.contains(PeriodsOperations.Replace.Replace) then
          periods.deleteSeedExcept(dataset.authorities.flatMap(authority => authority.periods.map(_.id)))
        else Right(PeriodService.Count.counted(0))
      _ <- dataset.version match
        case Some(version) =>
          periods.setSeedVersion(PeriodService.SeedName("periods"), PeriodService.SeedVersion.lift.carried(version))
        case None => Right(())
      presets <- periods.presetCount
    yield written
      .modify(_.presets)
      .setTo(WirePeriod.ImportResult.Presets.lift.carried(presets))
      .modify(_.removed)
      .setTo(WirePeriod.ImportResult.Removed.lift.carried(removed))

  def imported(
      collections: Vector[PeriodsOperations.Collection],
      dataset: Option[WireDataset],
      body: PeriodsOperations.DatasetBody
  )(using granted: Granted.CatalogueWrite): Either[Problems, WirePeriod.ImportResult] =
    for
      parsed <- PeriodoDataset.parse(body, bounds)
      filtered = PeriodoDataset.only(
        parsed,
        collections.map(value => HistoricalPeriod.Id.lifted(value.shown.trim)).toSet
      )
      written <- write(filtered, datasetKind(dataset))
    yield written

  def fetch(
      source: PeriodsOperations.Source,
      collections: Vector[PeriodsOperations.Collection]
  )(using granted: Granted.CatalogueWrite): Either[Problems, WirePeriod.ImportResult] =
    if source.shown.trim.toLowerCase(Locale.ROOT) != "periodo" then
      Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource))
    else
      val wanted = collections.map(_.shown.trim).filter(_.nonEmpty) match
        case Vector() => sources.collections.map(_.shown)
        case asked    => asked
      for
        raw <- sources.download(source)
        parsed <- PeriodoDataset.parse(raw, bounds)
        filtered = PeriodoDataset.only(parsed, wanted.map(HistoricalPeriod.Id.lifted(_)).toSet)
        _ <-
          if filtered.authorities.isEmpty then
            Left(
              NonEmptyVector.one(
                HistoricalPeriod.Problem.NoCollection(
                  wanted.map(HistoricalPeriod.Id.lifted(_)).toVector,
                  HistoricalPeriod.Malformed.lifted(s"no PeriodO collection ${wanted.mkString(", ")} in the dump")
                )
              )
            )
          else Right(())
        written <- write(filtered, Dataset.Seed)
      yield written

  private def write(dataset: PeriodoDataset, kind: Dataset)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePeriod.ImportResult] =
    val roots = !PeriodoDataset.curated(dataset)
    val ids = dataset.authorities.flatMap(authority => authority.id +: authority.periods.map(_.id))
    for
      placement <- periods.placement(ids)
      rows = PeriodoDataset.toPeriods(dataset, placement, roots)
      written <- periods.write(rows, kind)(using creator(granted.principal))
      presets <- periods.presetCount
    yield WirePeriod.ImportResult(
      periods = WirePeriod.ImportResult.Periods.lift.carried(written),
      roots = WirePeriod.ImportResult.Roots.lift.carried(
        PeriodService.Count.counted(if roots then dataset.authorities.count(_.periods.nonEmpty) else 0)
      ),
      presets = WirePeriod.ImportResult.Presets.lift.carried(presets),
      skipped = dataset.skipped.take(PeriodoDataset.skippedListedCount).map(wireSkipped),
      skippedCount = WirePeriod.ImportResult.SkippedCount.lift.carried(PeriodService.Count.of(dataset.skipped)),
      removed = WirePeriod.ImportResult.Removed.lift.carried(PeriodService.Count.counted(0))
    )

object PeriodsControllers:
  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)

  private def bound(name: String, value: Option[WireYear]): Either[Problems, Option[Year]] =
    value match
      case None       => Right(None)
      case Some(read) =>
        Year.lift.parsed(read).map(Some(_)).left.map { refusal =>
          NonEmptyVector.one(
            HistoricalPeriod.Problem.NotAYear(
              HistoricalPeriod.Bound.lifted(name),
              HistoricalPeriod.Malformed.lifted(s"${read.shown}: ${refusal.reason.text}")
            )
          )
        }

  private def datasetKind(dataset: Option[WireDataset]): Dataset =
    dataset match
      case Some(WireDataset.Seed)  => Dataset.Seed
      case Some(WireDataset.Local) => Dataset.Local
      case None                    => Dataset.Local

  def wire(period: HistoricalPeriod): Either[Problems, WirePeriod] =
    period.period.start
      .zip(period.period.end)
      .toRight(NonEmptyVector.one(HistoricalPeriod.Problem.Unbounded(period.id)))
      .map { (start, end) =>
        period
          .into[WirePeriod]
          .withFieldConst(
            _.period,
            WirePeriod.Span(start = WireYear.lift.carried(start), end = WireYear.lift.carried(end))
          )
          .withFieldComputed(_.preset, _.preset.map(presetRegion))
          .transform
      }

  private def wired(periods: Vector[HistoricalPeriod]): Either[Problems, Vector[WirePeriod]] =
    val converted = periods.map(wire)
    NonEmptyVector
      .from(converted.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(converted.flatMap(_.toOption))

  def presetRegion(region: PresetRegion): WirePreset = region match
    case PresetRegion.Aegean            => WirePreset.Aegean
    case PresetRegion.Anatolia          => WirePreset.Anatolia
    case PresetRegion.BritainIreland    => WirePreset.BritainIreland
    case PresetRegion.CentralAsia       => WirePreset.CentralAsia
    case PresetRegion.CentralEurope     => WirePreset.CentralEurope
    case PresetRegion.China             => WirePreset.China
    case PresetRegion.Cyprus            => WirePreset.Cyprus
    case PresetRegion.EasternEurope     => WirePreset.EasternEurope
    case PresetRegion.Egypt             => WirePreset.Egypt
    case PresetRegion.Iberia            => WirePreset.Iberia
    case PresetRegion.Iran              => WirePreset.Iran
    case PresetRegion.Italy             => WirePreset.Italy
    case PresetRegion.LevantMesopotamia => WirePreset.LevantMesopotamia
    case PresetRegion.Scandinavia       => WirePreset.Scandinavia
    case PresetRegion.SouthAsia         => WirePreset.SouthAsia
    case PresetRegion.SoutheastEurope   => WirePreset.SoutheastEurope
    case PresetRegion.Broad             => WirePreset.Broad

  def wireSkipped(skipped: SkippedPeriod): WirePeriod.SkippedPeriod =
    WirePeriod.SkippedPeriod(
      id = WirePeriod.Id.lift.carried(skipped.id),
      label = WirePeriod.Label.lift.carried(skipped.label),
      reason = skipReason(skipped.reason),
      detail = WirePeriod.SkipDetail.lift.carried(skipped.detail)
    )

  private def skipReason(reason: SkippedPeriod.Reason): WirePeriod.Skip = reason match
    case SkippedPeriod.Reason.NoSpan          => WirePeriod.Skip.NoSpan
    case SkippedPeriod.Reason.EndsBeforeStart => WirePeriod.Skip.EndsBeforeStart
    case SkippedPeriod.Reason.OutOfRange      => WirePeriod.Skip.OutOfRange
    case SkippedPeriod.Reason.ImplausibleSpan => WirePeriod.Skip.ImplausibleSpan
