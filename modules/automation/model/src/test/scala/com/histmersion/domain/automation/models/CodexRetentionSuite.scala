package com.histmersion
package domain.automation.models

import util.process.{Run, Tool}
import util.storage.Key

import munit.FunSuite

import java.time.{Duration, Instant}

final class CodexRetentionSuite extends FunSuite:
  private val instant = Instant.parse("2026-12-19T06:00:00Z")
  private val now = CodexRetention.Moment.of(instant)

  private def ago(period: Duration): CodexRetention.Moment = CodexRetention.Moment.of(instant.minus(period))

  private def policy(
      days: CodexRetention.Days,
      hours: CodexRetention.Hours,
      vacuum: CodexRetention.Vacuum
  ): CodexRetention =
    CodexRetention(
      days,
      vacuum,
      hours,
      Tool("sqlite3"),
      Run.Limits(Run.Time(600000L), Run.Output(4096), Run.Grace(250L))
    )

  private def transcript(key: Key, daysOld: Long): CodexRetention.Transcript =
    CodexRetention.Transcript(key, CodexRetention.Bytes(10L), ago(Duration.ofDays(daysOld)))

  test("only transcripts under sessions/ or archived_sessions/ older than keep-days, oldest first"):
    val files = Vector(
      transcript(Key("sessions/2026/09/01/rollout-a.jsonl"), 40),
      transcript(Key("sessions/2026/10/20/rollout-b.jsonl"), 3),
      transcript(Key("archived_sessions/rollout-c.jsonl"), 60),
      transcript(Key("auth.json"), 400),
      transcript(Key("state_5.sqlite"), 400),
      transcript(Key("extractor.config.toml"), 400),
      transcript(Key("sessions"), 400)
    )
    assertEquals(
      policy(CodexRetention.Days(14), CodexRetention.Hours(24), CodexRetention.Vacuum.On).stale(files, now).map(_.key),
      Vector(Key("archived_sessions/rollout-c.jsonl"), Key("sessions/2026/09/01/rollout-a.jsonl"))
    )
    assertEquals(
      policy(CodexRetention.Days(0), CodexRetention.Hours(24), CodexRetention.Vacuum.On).stale(files, now),
      Vector.empty
    )

  test("the SQLite files at the top of the home, not their journals; a pass is due once per interval"):
    val names = Vector(
      Key("state_5.sqlite-wal"),
      Key("thread_history_1.sqlite"),
      Key("state_5.sqlite"),
      Key("auth.json"),
      Key("sessions/x.sqlite")
    )
    val daily = policy(CodexRetention.Days(14), CodexRetention.Hours(24), CodexRetention.Vacuum.On)
    assertEquals(daily.vacuumed(names), Vector(Key("state_5.sqlite"), Key("thread_history_1.sqlite")))
    assertEquals(
      policy(CodexRetention.Days(14), CodexRetention.Hours(24), CodexRetention.Vacuum.Off).vacuumed(names),
      Vector.empty
    )
    assert(daily.due(None, now))
    assert(!daily.due(Some(ago(Duration.ofDays(1).minusMillis(1))), now))
    assert(daily.due(Some(ago(Duration.ofDays(1))), now))
    assert(
      !policy(CodexRetention.Days(14), CodexRetention.Hours(0), CodexRetention.Vacuum.On).due(None, now),
      "0 = no automatic pass"
    )
