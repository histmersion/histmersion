package com.histmersion
package domain.catalogue.periods

import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import util.data.exchange.Span

import munit.FunSuite

final class PeriodWireSuite extends FunSuite:
  private def period(span: Span): HistoricalPeriod = HistoricalPeriod(
    id = HistoricalPeriod.Id("wire"),
    label = HistoricalPeriod.Label("Wire"),
    authority = Some(HistoricalPeriod.Authority("test")),
    period = span,
    region = Some(HistoricalPeriod.Region("region")),
    parentId = None,
    preset = Some(PresetRegion.Aegean)
  )

  test("finite period wire fields retain master's required bounds"):
    val canonical = period(Span.from(start = Some(Year(-1600L)), end = Some(Year(-1100L))).toOption.get)
    val wire = PeriodsControllers.wire(canonical).toOption.get
    assertEquals(wire.id.shown, "wire")
    assertEquals(wire.period.start.shown, "-1600")
    assertEquals(wire.period.end.shown, "-1100")
    assertEquals(wire.region.map(_.shown), Some("region"))
    assert(wire.preset.isDefined)

  test("the finite public representation refuses open bounds without inventing years"):
    val canonical = period(Span.from(start = None, end = Some(Year(-1100L))).toOption.get)
    assertEquals(
      PeriodsControllers.wire(canonical).left.map(_.head),
      Left(HistoricalPeriod.Problem.Unbounded(canonical.id))
    )
