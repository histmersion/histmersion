package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.research.stored.{LedgerStored, ResearchLine}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ResearchLineReviewSuite extends FunSuite:
  private val document = """{"slug":"zz-article","entries":[],"lessons":[]}"""
  private val at = Article.Time.of(Clock.fixed(Instant.parse("2030-01-04T00:00:00Z"), ZoneOffset.UTC))
  private val ledger = LedgerStored.ledger(document).getOrElse(fail("the stored ledger is readable"))

  private def review(stored: Option[ArticleExchange.Review.Document]): ArticleExchange.Review =
    ArticleExchange.Review(ledger, Creator.unrecorded, None, at, stored)

  test("a ledger travels as its stored document, so a key it lacks stays absent after a round trip"):
    val line = ResearchLine.Review.of(review(Some(LedgerStored.document(document))))
    val read = readFromString[ResearchLine.Review](writeToString(line))
    assertEquals(read.document, document)
    assertEquals(LedgerStored.ledger(read.document), Some(ledger))

  test("a ledger with no stored document travels as next writes it"):
    assertEquals(ResearchLine.Review.of(review(None)).document, LedgerStored.written(ledger))

  test("a line that carries the ledger as an object is read as that document"):
    val line = readFromString[ResearchLine.Review](
      s"""{"ledger":$document,"creator":${writeToString(
          ResearchLine.Review.of(review(None)).creator
        )},"updatedAt":"2030-01-04T00:00:00Z"}"""
    )
    assertEquals(LedgerStored.ledger(line.document), Some(ledger))
    assert(!line.document.contains("task"), line.document)
