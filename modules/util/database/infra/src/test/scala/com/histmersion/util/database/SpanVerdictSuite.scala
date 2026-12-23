package com.histmersion
package util.database

import kernel.boundary.db.PeriodDb
import util.database.SpanCorrection.{Row, Verdict}

import munit.FunSuite

final class SpanVerdictSuite extends FunSuite:
  private def judged(text: String): Option[Verdict] = SpanCorrection.verdict(Row.Span.written(text))

  private def correctable(text: String): Option[Verdict] = Some(Verdict.Correctable(Row.Span.written(text)))

  test("a span of historical years needs no correction"):
    assertEquals(judged("[1,5)"), None)
    assertEquals(judged("[-30,0)"), None)
    assertEquals(judged("[-10000000,-200)"), None)
    assertEquals(judged("[1000000,1000001)"), None)
    assertEquals(judged("(,)"), None)
    assertEquals(judged("[-3,)"), None)

  test("a start of 0 becomes 1, an end of 0 becomes -1, a start below -10000000 becomes it"):
    assertEquals(judged("[0,5)"), correctable("[1,5)"))
    assertEquals(judged("[-30,1)"), correctable("[-30,0)"))
    assertEquals(judged("[-14000001,-200)"), correctable("[-10000000,-200)"))
    assertEquals(judged("[0,)"), correctable("[1,)"))
    assertEquals(judged("(,1)"), correctable("(,0)"))
    assertEquals(judged("[-20000000,1)"), correctable("[-10000000,0)"))

  test("a span the rule cannot bring into history is uncorrectable"):
    assertEquals(judged("[0,1)"), Some(Verdict.Uncorrectable))
    assertEquals(judged("[-14000001,-12000000)"), Some(Verdict.Uncorrectable))
    assertEquals(judged("[5,2000000)"), Some(Verdict.Uncorrectable))
    assertEquals(judged("[2000000,2000005)"), Some(Verdict.Uncorrectable))
    assertEquals(judged("[0,2000000)"), Some(Verdict.Uncorrectable))

  test("every correction lands inside history, so a second pass finds nothing"):
    val bounds = Vector(
      None,
      Some(-20000000L),
      Some(-10000001L),
      Some(-10000000L),
      Some(-9999999L),
      Some(-1L),
      Some(0L),
      Some(1L),
      Some(2L),
      Some(1000000L),
      Some(1000001L),
      Some(1000002L)
    )
    val spans = for
      lower <- bounds
      upper <- bounds
      if lower.zip(upper).forall((start, bound) => start < bound)
    yield lower.fold("(")(start => s"[${start.toString}") + "," + upper.fold(")")(bound => s"${bound.toString})")
    spans.foreach { span =>
      judged(span) match
        case Some(Verdict.Correctable(after)) =>
          assertEquals(SpanCorrection.verdict(after), None, s"$span corrected once")
        case Some(Verdict.Uncorrectable) => assert(PeriodDb.outsideHistory(span), span)
        case None                        => assert(!PeriodDb.outsideHistory(span), span)
    }
    assert(spans.size > 60)
