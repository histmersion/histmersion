package com.histmersion
package upstreams.media

import munit.FunSuite

final class MapDatesSuite extends FunSuite:
  private def years(text: String): Option[(Int, Int)] =
    MapDates.Phrase.period(MapDates.Phrase.of(text)).map(period => (period.start.plain, period.end.plain))

  test("a map is dated from the earliest to the latest four-digit year it names"):
    Vector(
      "1880" -> Some((1880, 1880)),
      "[1880?]" -> Some((1880, 1880)),
      "1880-1885" -> Some((1880, 1885)),
      "1885, revised 1880 and 1902" -> Some((1880, 1902)),
      "ca. 1750" -> Some((1750, 1750)),
      "0999 to 1001" -> Some((999, 1001)),
      "0000" -> Some((0, 0))
    ).foreach((text, expected) => assertEquals(years(text), expected, text))

  test("runs of other lengths are not years and an undated phrase has no period"):
    Vector("", "undated", "188", "18805", "123456789", "15th century", "1880s".drop(4), "17--")
      .foreach(text => assertEquals(years(text), None, text))
    assertEquals(years("18805 and 1901"), Some((1901, 1901)))
    assertEquals(years("1880s"), Some((1880, 1880)))
    assertEquals(years("map 1880\nprinted 1890"), Some((1880, 1890)))
