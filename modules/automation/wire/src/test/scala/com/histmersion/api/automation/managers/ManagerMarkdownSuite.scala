package com.histmersion
package api.automation.managers

import api.kernel.Markdown
import api.kernel.creator.Creation
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class ManagerMarkdownSuite extends FunSuite:
  import ManagerMarkdownSuite.{Amount, Moment, Text, Words}

  private def at: ManagerInfo.At = ManagerInfo.At.lift.carried(Moment.of(Instant.parse("2026-12-20T12:00:00Z")))

  private def watcher(
      spent: ManagerInfo.Spent,
      tokens: ManagerInfo.Tokens,
      backlog: Option[ManagerInfo.Backlog]
  ): ManagerInfo = ManagerInfo(
    id = ManagerInfo.Id("watch:bronze-age"),
    kind = ManagerInfo.Kind("watch"),
    goal = None,
    state = ManagerInfo.State("active"),
    pauseRuns = ManagerInfo.Flag(literal = false),
    settings = Vector.empty,
    effective = Vector(ManagerInfo.Spec("dailyUsd=2.0")),
    status = None,
    cron = None,
    nextTick = None,
    createdAt = at,
    updatedAt = at,
    creator = Creation(Creation.Kind.Unattributed, None, None, None, None, None),
    counts = ManagerInfo.Counts(Vector.empty, Vector.empty, ManagerInfo.Count(0), ManagerInfo.Count(2)),
    lastEvent = None,
    spentTodayUsd = spent,
    tokensToday = tokens,
    backlog = backlog
  )

  test("a manager says its runs in flight and today's spend against its daily cap, in master's words"):
    val quiet = watcher(ManagerInfo.Spent.none, ManagerInfo.Tokens.none, None)
    assertEquals(Words.of(quiet.today), "today 0.00 of 2.0 USD")
    assert(Text.of(quiet.markdown).contains("; 2 run(s) in flight; today 0.00 of 2.0 USD"), Text.of(quiet.markdown))
    val busy = watcher(Amount.spent(BigDecimal("0.0421")), ManagerInfo.Tokens(70_812_345L), None)
    assertEquals(Words.of(busy.today), "today 0.0421 of 2.0 USD, 70.8M tokens")
    assertEquals(
      Words.of(watcher(Amount.spent(BigDecimal("3.5")), ManagerInfo.Tokens(1_250L), None).today),
      "today 3.50 of 2.0 USD, 1.3k tokens"
    )

  test("a watcher's backlog says how long it drains at the current allowance, as master's did"):
    def line(waiting: Int, days: Option[Int]): Option[String] =
      watcher(
        ManagerInfo.Spent.none,
        ManagerInfo.Tokens.none,
        Some(ManagerInfo.Backlog(Amount.count(waiting), days.map(Amount.count)))
      ).backlogLine.map(Words.of)
    assertEquals(line(0, Some(0)), None)
    assertEquals(
      line(1, Some(0)),
      Some("1 legal open-access work in the ingest backlog (drained today at the current allowance)")
    )
    assertEquals(
      line(3, Some(1)),
      Some("3 legal open-access works in the ingest backlog (~1 more day at the current allowance)")
    )
    assertEquals(
      line(9, Some(4)),
      Some("9 legal open-access works in the ingest backlog (~4 more days at the current allowance)")
    )
    assertEquals(
      line(2, None),
      Some(
        "2 legal open-access works in the ingest backlog (not draining: auto-ingest off, a cap of 0, or the watcher not active)"
      )
    )
    val shown = Text.of(
      watcher(
        ManagerInfo.Spent.none,
        ManagerInfo.Tokens.none,
        Some(ManagerInfo.Backlog(Amount.count(3), None))
      ).markdown
    )
    assert(shown.contains("; 3 legal open-access works in the ingest backlog"), shown)

object ManagerMarkdownSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def of(instant: Instant): Moment.T = carry(instant)

  private object Text extends Newtype[String, Pure]:
    def of(markdown: Markdown): String = unwrap(lift.carried(markdown))

  private object Amount extends Newtype[BigDecimal, Pure]:
    def spent(amount: BigDecimal): ManagerInfo.Spent = ManagerInfo.Spent.lift.carried(carry(amount))
    def count(count: Int): ManagerInfo.Count = ManagerInfo.Count.lift.carried(Ints.of(count))

  private object Words extends Newtype[String, Pure]:
    def of(text: ManagerInfo.Text): String = unwrap(lift.carried(text))

  private object Ints extends Newtype[Int, Pure]:
    def of(count: Int): Ints.T = carry(count)
