package com.histmersion
package web.explore

import api.catalogue.periods.{HistoricalPeriod, PresetRegion}
import api.kernel.time.Year

import munit.FunSuite

final class PresetGroupSuite extends FunSuite:
  private def period(
      id: HistoricalPeriod.Id,
      label: HistoricalPeriod.Label,
      span: HistoricalPeriod.Span,
      preset: Option[PresetRegion],
      authority: Option[HistoricalPeriod.Authority] = None,
      region: Option[HistoricalPeriod.Region] = None
  ): HistoricalPeriod =
    HistoricalPeriod(
      id = id,
      label = label,
      authority = authority,
      period = span,
      region = region,
      parentId = None,
      preset = preset
    )

  private val late = period(
    id = HistoricalPeriod.Id("lh3"),
    label = HistoricalPeriod.Label("Late Helladic III"),
    span = HistoricalPeriod.Span(start = Year(-1400L), end = Year(-1050L)),
    preset = Some(PresetRegion.Aegean),
    authority = Some(HistoricalPeriod.Authority("PeriodO p0abc12 · Dickinson 1994")),
    region = Some(HistoricalPeriod.Region("Greek mainland"))
  )
  private val middle = period(
    id = HistoricalPeriod.Id("mh"),
    label = HistoricalPeriod.Label("Middle Helladic"),
    span = HistoricalPeriod.Span(start = Year(-2000L), end = Year(-1600L)),
    preset = Some(PresetRegion.Aegean)
  )
  private val iron = period(
    id = HistoricalPeriod.Id("ia"),
    label = HistoricalPeriod.Label("Iron Age"),
    span = HistoricalPeriod.Span(start = Year(-1200L), end = Year(-586L)),
    preset = Some(PresetRegion.LevantMesopotamia)
  )
  private val loose = period(
    id = HistoricalPeriod.Id("x"),
    label = HistoricalPeriod.Label("Unlisted"),
    span = HistoricalPeriod.Span(start = Year(-100L), end = Year(100L)),
    preset = None,
    authority = Some(HistoricalPeriod.Authority("Someone"))
  )

  test("presets group by region in the regions' order, each group earliest first, the unlisted left out"):
    val groups = PresetGroup.of(Vector(iron, late, loose, middle))
    assertEquals(groups.map(_.region), Vector(PresetRegion.Aegean, PresetRegion.LevantMesopotamia))
    assertEquals(groups.head.presets, Vector(middle, late))
    assertEquals(groups.map(_.label), Vector("Aegean", "Levant and Mesopotamia"))

  test("a row says where the definition applies and who defines it, its title all of it"):
    assertEquals(PresetGroup.where(late), "Greek mainland")
    assertEquals(PresetGroup.who(late), "Dickinson 1994")
    assertEquals(PresetGroup.periodo(late), Some("p0abc12"))
    assertEquals(PresetGroup.meta(late), "Greek mainland · Dickinson 1994")
    val hint = PresetGroup.hint(late)
    assert(hint.contains("applies to: Greek mainland"), hint)
    assert(hint.contains("defined by: Dickinson 1994"), hint)
    assert(hint.contains("PeriodO p0abc12"), hint)
    assertEquals(PresetGroup.meta(middle), "")
    assertEquals(PresetGroup.who(loose), "Someone")
    assertEquals(PresetGroup.periodo(loose), None)

  test("every region has its heading"):
    PresetRegion.values.foreach(region => assert(PresetGroup.label(region).nonEmpty, region))
