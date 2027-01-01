package com.histmersion
package web.explore

import api.catalogue.periods.{HistoricalPeriod, PresetRegion}
import api.kernel.time.Year
import kernel.boundary.dom.DomValue

final case class PresetGroup(region: PresetRegion, presets: Vector[HistoricalPeriod]) derives CanEqual:
  def label: String = PresetGroup.label(region)

object PresetGroup:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def of(periods: Vector[HistoricalPeriod]): Vector[PresetGroup] =
    val byRegion = periods.flatMap(period => period.preset.map(_ -> period)).groupMap(_._1)(_._2)
    PresetRegion.values.toVector.flatMap(region =>
      byRegion
        .get(region)
        .map(found =>
          PresetGroup(
            region,
            found.sortBy(period => (period.period.start, period.period.end, written(period.label)))
          )
        )
    )

  def years(period: HistoricalPeriod): String =
    Year.span(start = Some(period.period.start), end = Some(period.period.end))

  def where(period: HistoricalPeriod): String = period.region.fold("")(written(_))

  def who(period: HistoricalPeriod): String =
    period.authority.fold("") { authority =>
      val text = written(authority)
      text.split(" · ", 2) match
        case Array(id, rest) if id.startsWith("PeriodO ") => rest
        case _                                            => text
    }

  def periodo(period: HistoricalPeriod): Option[String] =
    period.authority
      .map(written(_))
      .filter(_.startsWith("PeriodO "))
      .map(_.drop("PeriodO ".length).takeWhile(!_.isWhitespace))

  def meta(period: HistoricalPeriod): String = Vector(where(period), who(period)).filter(_.nonEmpty).mkString(" · ")

  def hint(period: HistoricalPeriod): String =
    Vector(
      s"${written(period.label)}, ${years(period)}",
      Some(where(period)).filter(_.nonEmpty).fold("")(shown => s"applies to: $shown"),
      Some(who(period)).filter(_.nonEmpty).fold("")(shown => s"defined by: $shown"),
      periodo(period).fold("")(id => s"PeriodO $id")
    ).filter(_.nonEmpty).mkString("\n")

  def label(region: PresetRegion): String = region match
    case PresetRegion.Aegean            => "Aegean"
    case PresetRegion.Anatolia          => "Anatolia"
    case PresetRegion.BritainIreland    => "Britain and Ireland"
    case PresetRegion.CentralAsia       => "Central Asia"
    case PresetRegion.CentralEurope     => "Central Europe"
    case PresetRegion.China             => "China"
    case PresetRegion.Cyprus            => "Cyprus"
    case PresetRegion.EasternEurope     => "Eastern Europe"
    case PresetRegion.Egypt             => "Egypt"
    case PresetRegion.Iberia            => "Iberia"
    case PresetRegion.Iran              => "Iran"
    case PresetRegion.Italy             => "Italy"
    case PresetRegion.LevantMesopotamia => "Levant and Mesopotamia"
    case PresetRegion.Scandinavia       => "Scandinavia"
    case PresetRegion.SouthAsia         => "South Asia"
    case PresetRegion.SoutheastEurope   => "Southeast Europe"
    case PresetRegion.Broad             => "Continent-wide definitions"
