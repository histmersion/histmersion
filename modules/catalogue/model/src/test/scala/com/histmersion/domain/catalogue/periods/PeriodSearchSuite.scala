package com.histmersion.domain.catalogue.periods

import com.histmersion.domain.kernel.time.{Period, Year}
import munit.FunSuite

final class PeriodSearchSuite extends FunSuite:
  private def spanned(start: Year, end: Year): Period =
    Period.from(start = start, end = end).getOrElse(fail("no period"))

  private def bronzeAge: HistoricalPeriod =
    HistoricalPeriod(
      id = HistoricalPeriod.Id("p0ds9qjq7b2"),
      label = HistoricalPeriod.Label("Bronze Age"),
      authority = None,
      period = spanned(Year(-3200L), Year(-1050L)),
      region = Some(HistoricalPeriod.Region("Greece")),
      parentId = None,
      preset = Some(PresetRegion.Aegean)
    )

  private def byText(text: PeriodSearch.Text): PeriodSearch =
    PeriodSearch(text = Some(text), region = None, from = None, to = None)

  private def byRegion(region: PeriodSearch.Region): PeriodSearch =
    PeriodSearch(text = None, region = Some(region), from = None, to = None)

  private def bySpan(from: Option[Year], to: Option[Year]): PeriodSearch =
    PeriodSearch(text = None, region = None, from = from, to = to)

  test("the text is a case-insensitive substring of the label, trimmed; blank asks for everything"):
    assert(PeriodSearch.matches(byText(PeriodSearch.Text("bronze")), bronzeAge))
    assert(PeriodSearch.matches(byText(PeriodSearch.Text("  BRONZE age ")), bronzeAge))
    assert(!PeriodSearch.matches(byText(PeriodSearch.Text("iron")), bronzeAge))
    assert(PeriodSearch.matches(byText(PeriodSearch.Text("   ")), bronzeAge))
    assert(PeriodSearch.matches(PeriodSearch(text = None, region = None, from = None, to = None), bronzeAge))

  test("the region is an exact case-insensitive match, trimmed; blank asks for everything"):
    assert(PeriodSearch.matches(byRegion(PeriodSearch.Region("greece")), bronzeAge))
    assert(PeriodSearch.matches(byRegion(PeriodSearch.Region(" GREECE ")), bronzeAge))
    assert(!PeriodSearch.matches(byRegion(PeriodSearch.Region("greec")), bronzeAge))
    assert(!PeriodSearch.matches(byRegion(PeriodSearch.Region("asia")), bronzeAge))
    assert(PeriodSearch.matches(byRegion(PeriodSearch.Region("")), bronzeAge))

  test("from and to keep the periods overlapping the asked span, bounds included"):
    assert(PeriodSearch.matches(bySpan(from = Some(Year(-1500L)), to = Some(Year(-1300L))), bronzeAge))
    assert(PeriodSearch.matches(bySpan(from = Some(Year(-1050L)), to = Some(Year(-1050L))), bronzeAge))
    assert(PeriodSearch.matches(bySpan(from = Some(Year(-3200L)), to = None), bronzeAge))
    assert(!PeriodSearch.matches(bySpan(from = Some(Year(-1049L)), to = None), bronzeAge))
    assert(PeriodSearch.matches(bySpan(from = None, to = Some(Year(-3200L))), bronzeAge))
    assert(!PeriodSearch.matches(bySpan(from = None, to = Some(Year(-3201L))), bronzeAge))
    assert(PeriodSearch.matches(bySpan(from = Some(Year(-5000L)), to = Some(Year(2000L))), bronzeAge))

  test("a search pattern escapes the SQL wildcards of its text"):
    assertEquals(PeriodSearch.Text.like(PeriodSearch.Text("100% _ \\")), Some(PeriodSearch.Like("%100\\% \\_ \\\\%")))
    assertEquals(PeriodSearch.Text.like(PeriodSearch.Text("   ")), None)
