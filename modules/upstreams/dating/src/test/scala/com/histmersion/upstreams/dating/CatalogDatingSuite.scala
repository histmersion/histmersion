package com.histmersion.upstreams.dating

import com.histmersion.upstreams.dating.CatalogDating.*
import munit.FunSuite

final class CatalogDatingSuite extends FunSuite:
  private def y(value: Long): HistoricalYear = HistoricalYear.of(value)
  private def a(value: Long): AstronomicalYear = AstronomicalYear.of(value)
  private def margin(value: Long): YearMargin = YearMargin.of(value)

  test("historical shifts skip zero and astronomical conversion matches master"):
    assertEquals(CatalogDating.shift(y(-10L), YearShift(30L)), y(21L))
    assertEquals(CatalogDating.shift(y(5L), YearShift(-10L)), y(-6L))
    assertEquals(CatalogDating.toAstronomical(y(-52L)), a(-51L))
    assertEquals(CatalogDating.fromAstronomical(a(0L)), y(-1L))
    assertEquals(CatalogDating.fromAstronomical(a(-51L)), y(-52L))

  test("uncertain dates widen only the exterior; disjoint bounds keep the certain core"):
    assertEquals(
      CatalogDating.span(start = Some(CatalogDating.year(y(-1610L), Some(margin(14L)))), end = None),
      Span(notBefore = Some(y(-1624L)), notAfter = Some(y(-1596L)))
    )
    assertEquals(
      CatalogDating.span(start = None, end = Some(CatalogDating.year(y(79L)))),
      Span(notBefore = Some(y(79L)), beginBy = Some(y(79L)), endFrom = Some(y(79L)), notAfter = Some(y(79L)))
    )
    assertEquals(
      CatalogDating.span(
        start = Some(CatalogDating.year(y(-500L), Some(margin(10L)))),
        end = Some(CatalogDating.year(y(-450L), Some(margin(10L))))
      ),
      Span(notBefore = Some(y(-510L)), beginBy = Some(y(-490L)), endFrom = Some(y(-460L)), notAfter = Some(y(-440L)))
    )
    assertEquals(CatalogDating.span(start = None, end = None), Span())
    assertEquals(CatalogDating.year(y(1L), Some(margin(2L))), Bound(lo = y(-2L), hi = y(3L)))
    assertEquals(CatalogDating.year(y(79L), Some(margin(-5L))), Bound(lo = y(79L), hi = y(79L)))

  test("ISO signs and coarse Wikidata precision preserve BCE behaviour"):
    assertEquals(CatalogDating.isoYear(XsdYearText("-0051-07-01T00:00:00Z")), Some(a(-51L)))
    assertEquals(CatalogDating.isoYear(XsdYearText("+0410-08-24T00:00:00Z")), Some(a(410L)))
    assertEquals(CatalogDating.isoYear(XsdYearText("unknown")), None)
    assertEquals(CatalogDating.isoYear(XsdYearText("-+0042")), None)
    assertEquals(CatalogDating.wikidata(a(-51L), WikidataPrecision(9)), Bound(lo = y(-52L), hi = y(-52L)))
    assertEquals(CatalogDating.wikidata(a(-51L), WikidataPrecision(11)), Bound(lo = y(-52L), hi = y(-52L)))
    assertEquals(CatalogDating.wikidata(a(-51L), WikidataPrecision(8)), Bound(lo = y(-71L), hi = y(-42L)))
    assertEquals(CatalogDating.wikidata(a(-450L), WikidataPrecision(7)), Bound(lo = y(-601L), hi = y(-302L)))

  test("clamp applies the catalogue floor and present to every point"):
    val wide = Span(
      notBefore = Some(y(-11000L)),
      beginBy = Some(y(-10000L)),
      endFrom = Some(y(1990L)),
      notAfter = Some(y(2100L))
    )
    assertEquals(
      CatalogDating.clamp(wide, Limits(y(2026L), Some(y(-9700L)))),
      Span(notBefore = Some(y(-9700L)), beginBy = Some(y(-9700L)), endFrom = Some(y(1990L)), notAfter = Some(y(2026L)))
    )
    assertEquals(CatalogDating.clamp(Span(), Limits(y(2026L))), Span())

  test("central dating uses the start window and floors the astronomical midpoint"):
    assertEquals(
      CatalogDating.centralOf(
        Span(notBefore = Some(y(-510L)), beginBy = Some(y(-490L)), endFrom = Some(y(-460L)), notAfter = Some(y(-440L)))
      ),
      Some(y(-500L) -> margin(10L))
    )
    assertEquals(
      CatalogDating.centralOf(Span(notBefore = Some(y(-2251L)), notAfter = Some(y(2750L)))),
      Some(y(250L) -> margin(2500L))
    )
    assertEquals(
      CatalogDating.centralOf(Span(notBefore = Some(y(79L)), beginBy = Some(y(79L)))),
      Some(y(79L) -> margin(0L))
    )
    assertEquals(CatalogDating.centralOf(Span()), None)
