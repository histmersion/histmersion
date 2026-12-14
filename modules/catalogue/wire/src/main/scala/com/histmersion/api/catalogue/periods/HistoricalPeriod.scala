package com.histmersion
package api.catalogue.periods

import api.kernel.Markdown
import api.kernel.WireConfig.given
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class HistoricalPeriod(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: HistoricalPeriod.Span,
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    preset: Option[PresetRegion]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object HistoricalPeriod:
  def markdownList(listed: Vector[HistoricalPeriod]): Markdown =
    if listed.isEmpty then Markdown("_No periods._")
    else
      val rows = listed.map { period =>
        s"| `${period.id.shown}` | ${period.label.shown} | ${years(period.period)} | " +
          s"${period.region.fold("")(_.shown)} | " +
          s"${period.parentId.fold("")(parent => s"`${parent.shown}`")} | ${period.preset.fold("")(preset =>
              presetLabel(preset).shown
            )} |"
      }
      Markdown.lines(
        Vector(
          s"### ${listed.size} period(s)",
          "",
          "| id | label | years | region | part of | timeline preset |",
          "|---|---|---|---|---|---|"
        ) ++ rows
      )

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Authority = Authority.T
  object Authority extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  final case class Span(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec, KindlingsSchema

  object Span:
    def apply(start: Year, end: Year): Span = new Span(Some(start), Some(end))

  final case class Detail(
      period: HistoricalPeriod,
      parent: Option[HistoricalPeriod],
      children: Vector[HistoricalPeriod]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Detail:
    extension (detail: Detail)
      def markdown: Markdown =
        val period = detail.period
        val head = Vector(
          Some(s"### ${period.label.shown} `${period.id.shown}`"),
          Some(""),
          Some(
            s"- **years:** ${years(period.period)} (signed: `${period.period.start.fold("")(_.shown)}` to `${period.period.end.fold("")(_.shown)}`, BCE negative)"
          ),
          period.region.map(region => s"- **region:** ${region.shown}"),
          period.authority.map(authority => s"- **authority:** ${authority.shown}"),
          detail.parent.map(parent =>
            s"- **part of:** ${parent.label.shown} `${parent.id.shown}` (${years(parent.period)})"
          ),
          period.preset.map(preset => s"- **timeline preset:** under ${presetLabel(preset).shown}")
        ).flatten
        val kids =
          if detail.children.isEmpty then Vector.empty
          else
            Vector("", "**Divided into:**", "") ++
              detail.children.map(child =>
                s"- ${child.label.shown} `${child.id.shown}` — ${years(child.period)}" +
                  child.region.fold("")(region => s" · ${region.shown}")
              )
        Markdown.lines(head ++ kids)

  final case class SkippedPeriod(
      id: HistoricalPeriod.Id,
      label: HistoricalPeriod.Label,
      reason: HistoricalPeriod.Skip,
      detail: HistoricalPeriod.SkipDetail
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Skip derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("no_span") case NoSpan
    @named("ends_before_start") case EndsBeforeStart
    @named("out_of_range") case OutOfRange
    @named("implausible_span") case ImplausibleSpan

  type SkipDetail = SkipDetail.T
  object SkipDetail extends Newtype[String, Pure]

  final case class ImportResult(
      periods: ImportResult.Periods,
      roots: ImportResult.Roots,
      presets: ImportResult.Presets,
      skipped: Vector[SkippedPeriod],
      skippedCount: ImportResult.SkippedCount,
      removed: ImportResult.Removed
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object ImportResult:
    extension (result: ImportResult)
      def markdown: Markdown =
        val head =
          s"imported ${count(result.periods.shown.toLong, "period")}" +
            (if result.roots.shown.toLong > 0 then
               s", ${result.roots.shown} of them ${noun(result.roots.shown.toLong, "authority node")}"
             else "") +
            s" — ${count(result.presets.shown.toLong, "timeline preset")} in the store" +
            (if result.removed.shown.toLong > 0 then
               s"; removed ${count(result.removed.shown.toLong, "earlier seed period")} the seed no longer has"
             else "")
        if result.skippedCount.shown.toLong == 0 then Markdown.lines(Vector(head))
        else
          val more = result.skippedCount.shown.toLong - result.skipped.size
          Markdown.lines(
            Vector(
              head,
              "",
              s"skipped ${count(result.skippedCount.shown.toLong, "definition")} (not imported):"
            ) ++ result.skipped.map(skipped =>
              s"- `${skipped.id.shown}` ${skipped.label.shown}: ${skipped.detail.shown}"
            ) ++
              (if more > 0 then Vector(s"- …and $more more") else Vector.empty)
          )

    private def noun(count: Long, singular: String): String =
      if count == 1 then singular else s"${singular}s"

    private def count(count: Long, singular: String): String = s"$count ${noun(count, singular)}"

    type Periods = Periods.T
    object Periods extends Newtype[Int, Pure]

    type Roots = Roots.T
    object Roots extends Newtype[Int, Pure]

    type Presets = Presets.T
    object Presets extends Newtype[Int, Pure]

    type SkippedCount = SkippedCount.T
    object SkippedCount extends Newtype[Int, Pure]

    type Removed = Removed.T
    object Removed extends Newtype[Int, Pure]

  private def presetLabel(preset: PresetRegion): Label = preset match
    case PresetRegion.Aegean            => Label("Aegean")
    case PresetRegion.Anatolia          => Label("Anatolia")
    case PresetRegion.BritainIreland    => Label("Britain and Ireland")
    case PresetRegion.CentralAsia       => Label("Central Asia")
    case PresetRegion.CentralEurope     => Label("Central Europe")
    case PresetRegion.China             => Label("China")
    case PresetRegion.Cyprus            => Label("Cyprus")
    case PresetRegion.EasternEurope     => Label("Eastern Europe")
    case PresetRegion.Egypt             => Label("Egypt")
    case PresetRegion.Iberia            => Label("Iberia")
    case PresetRegion.Iran              => Label("Iran")
    case PresetRegion.Italy             => Label("Italy")
    case PresetRegion.LevantMesopotamia => Label("Levant and Mesopotamia")
    case PresetRegion.Scandinavia       => Label("Scandinavia")
    case PresetRegion.SouthAsia         => Label("South Asia")
    case PresetRegion.SoutheastEurope   => Label("Southeast Europe")
    case PresetRegion.Broad             => Label("Continent-wide definitions")

  private def year(value: Year): String =
    val number = value.shown.toLong
    if number < 0 then s"${-number} BCE"
    else if number == 0 then "1 BCE"
    else s"$number CE"

  private def years(span: Span): String =
    span.start.zip(span.end) match
      case Some((start, end)) if start == end => year(start)
      case _                                  => s"${span.start.fold("")(year)}–${span.end.fold("")(year)}"
