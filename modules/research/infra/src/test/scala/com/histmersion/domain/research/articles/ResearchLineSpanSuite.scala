package com.histmersion
package domain.research.articles

import domain.kernel.time.{Period, Year}
import domain.research.stored.ResearchLine
import util.data.exchange.{Bundle, Kind}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

final class ResearchLineSpanSuite extends FunSuite:
  private val line = Bundle.File.Lines(2)

  test("an article's closed span is its period; an open one is refused by line and field"):
    val closed = Period.from(start = Year(-30L), end = Year(14L)).fold(problems => fail(problems.toString), identity)
    assertEquals(ResearchLine.Span.of(closed).model(Kind.Article.entry, line), Right(closed))
    assertEquals(
      readFromString[ResearchLine.Span]("""{"start":-30}""").model(Kind.Article.entry, line),
      Left(NonEmptyVector.one(Bundle.Refused.OpenSpan(Kind.Article.entry, line, Bundle.Corrected.Field("period"))))
    )
