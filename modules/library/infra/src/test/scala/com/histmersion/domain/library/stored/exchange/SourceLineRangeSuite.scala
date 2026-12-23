package com.histmersion
package domain.library.stored.exchange

import domain.kernel.time.{Period, Year}
import util.data.exchange.{Bundle, Entry}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class SourceLineRangeSuite extends FunSuite:
  private val entry = Entry.Name("entities/sources.ndjson")
  private val line = Bundle.File.Lines(4)

  test("master's span shape is read, open bounds included; a period writes both years"):
    assertEquals(
      readFromString[SourceLine.Range]("""{"start":-5}"""),
      SourceLine.Range(start = Some(Year(-5L)), end = None)
    )
    assertEquals(
      readFromString[SourceLine.Range]("""{"end":9}"""),
      SourceLine.Range(start = None, end = Some(Year(9L)))
    )
    val closed = Period.from(start = Year(-5L), end = Year(9L)).fold(problems => fail(problems.toString), identity)
    assertEquals(writeToString(SourceLine.Range.of(closed)), """{"start":-5,"end":9}""")
    assertEquals(SourceLine.Range.of(closed).model(entry, line), Right(closed))

  test("a source's or finding's open span is refused by line and field, never read as no period"):
    val refused =
      Left(NonEmptyVector.one(Bundle.Refused.OpenSpan(entry, line, Bundle.Corrected.Field("period"))))
    assertEquals(SourceLine.Range(start = Some(Year(-5L)), end = None).model(entry, line), refused)
    assertEquals(SourceLine.Range(start = None, end = Some(Year(9L))).model(entry, line), refused)
    assertEquals(SourceLine.Range(start = None, end = None).model(entry, line), refused)
    assert(SourceLine.Range(start = Some(Year(9L)), end = Some(Year(-5L))).model(entry, line).isLeft)
