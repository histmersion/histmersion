package com.histmersion
package upstreams.media

import plugin.api.{Period, Year}

import munit.FunSuite

import scala.io.{Codec, Source}

final class FreeTextDatesSuite extends FunSuite:
  private def years(text: String): Option[(Int, Int)] =
    FreeTextDates.Phrase.period(FreeTextDates.Phrase.of(text)).map(period => (period.start.plain, period.end.plain))

  test("years, ranges, carried eras, centuries, millennia and hedges read as master read them"):
    Vector(
      "1550-1196 BCE" -> Some((-1550, -1196)),
      "305-30 BCE" -> Some((-305, -30)),
      "100 BCE-100 CE" -> Some((-100, 100)),
      "1539 BCE-395 CE" -> Some((-1539, 395)),
      "ca. 3300-ca. 2250 BCE" -> Some((-3300, -2250)),
      "ca. 1809" -> Some((1809, 1809)),
      "220-589" -> Some((220, 589)),
      "700-750 CE" -> Some((700, 750)),
      "1883 or 1884" -> Some((1883, 1884)),
      "5th century" -> Some((401, 500)),
      "5th century BCE" -> Some((-500, -401)),
      "12th-13th century" -> Some((1101, 1300)),
      "late 12th-early 13th century" -> Some((1101, 1300)),
      "mid-19th century" -> Some((1801, 1900)),
      "2nd millennium BCE" -> Some((-2000, -1001)),
      "1400 B.C.-1200 B.C." -> Some((-1400, -1200)),
      "1550–1196 BCE" -> Some((-1550, -1196))
    ).foreach((text, expected) => assertEquals(years(text), expected, text))

  test("uncertain, backwards, ordinal-only and unreadable phrases are not dated"):
    Vector("16th century?", "1550-1196", "New Kingdom", "", "undated", "12th", "1883/1884 or later", "0")
      .foreach(text => assertEquals(years(text), None, text))

  test("every phrase of master's recorded answers reads to the same years"):
    val source = Source.fromResource("media/free-text-dates.tsv")(using Codec.UTF8)
    val lines = try source.getLines().toVector
    finally source.close()
    assertEquals(lines.size, 18939)
    val differences = lines.filter { line =>
      val expected = line.split("\t", -1).toVector match
        case Vector(_, "-")        => None
        case Vector(_, start, end) => Some((start.toInt, end.toInt))
        case _                     => fail("malformed answer: " + line)
      years(line.take(line.indexOf('\t'))) != expected
    }
    assertEquals(differences, Vector.empty[String])
    assertEquals(lines.count(!_.endsWith("\t-")), 6036)

  test("the periods are built through the plugin period"):
    assertEquals(
      FreeTextDates.Phrase.period(FreeTextDates.Phrase("5th century")),
      Period.from(start = Year.of(401), end = Year.of(500)).toOption
    )
