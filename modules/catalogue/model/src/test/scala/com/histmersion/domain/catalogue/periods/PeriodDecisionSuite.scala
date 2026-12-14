package com.histmersion
package domain.catalogue.periods

import domain.kernel.time.{Period, Year}
import util.data.exchange.Span

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class PeriodDecisionSuite extends FunSuite:
  private def period: HistoricalPeriod = HistoricalPeriod(
    HistoricalPeriod.Id("home"),
    HistoricalPeriod.Label("The Age of Kings"),
    None,
    Period.from(start = Year(-1600L), end = Year(-1100L)).toOption.get,
    None,
    None,
    None
  )

  test("period identity matching follows master's label key and historical overlap"):
    val renamed = period
      .modify(_.id)
      .setTo(HistoricalPeriod.Id("foreign"))
      .modify(_.label)
      .setTo(HistoricalPeriod.Label("Age-Kings"))
    assertEquals(period.matches(renamed), HistoricalPeriod.Match.Same)
    val separated =
      renamed.modify(_.period).setTo(Span.from(start = Some(Year(-1000L)), end = Some(Year(-500L))).toOption.get)
    assertEquals(period.matches(separated), HistoricalPeriod.Match.Different)
    val boundary =
      renamed.modify(_.period).setTo(Span.from(start = Some(Year(-1100L)), end = Some(Year(-500L))).toOption.get)
    assertEquals(period.matches(boundary), HistoricalPeriod.Match.Same)

  test("same-id questions compare canonical fingerprints and the complete span; folds keep the local key"):
    val right = period
      .modify(_.id)
      .setTo(HistoricalPeriod.Id("foreign"))
      .modify(_.label)
      .setTo(HistoricalPeriod.Label("KINGS AGE THE OF"))
    assertEquals(period.equivalent(right), HistoricalPeriod.Match.Same)
    val left = StoredPeriod(period, Dataset.Seed)
    val offered =
      StoredPeriod(right.modify(_.authority).setTo(Some(HistoricalPeriod.Authority("foreign"))), Dataset.Local)
    assertEquals(left.folded(offered, StoredPeriod.Choice.Left), left)
    val folded = left.folded(offered, StoredPeriod.Choice.Right)
    assertEquals(folded.period.id, left.period.id)
    assertEquals(folded.period.authority, offered.period.authority)
    assertEquals(folded.dataset, Dataset.Local)
