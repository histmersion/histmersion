package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class RunWatchdogSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-22T00:00:00Z"), ZoneOffset.UTC)
  private def started: RunJobs.Stamp = RunJobs.Stamp.now(clock)
  private def policy: RunWatchdog.Settings = RunWatchdog.Settings(
    stall = Duration.ofMinutes(5),
    resume = Duration.ofMinutes(10),
    maximum = RunWatchdog.Maximum(3),
    heartbeat = Duration.ofSeconds(30),
    interruptedResume = Duration.ofMinutes(1)
  )
  private def record(warnings: Vector[RunJobs.Warning]): RunService.Record = RunService.Record(
    RunJobs.Row(
      IdSource.counting(clock.instant()).next[RunJobs.Row](),
      RunJobs.Status("running"),
      RunJobs.Pipeline("scripted"),
      RunJobs.Target("fixture"),
      RunJobs.Document("{}"),
      RunJobs.Dry.Yes,
      Creator.unrecorded,
      created = started,
      updated = started,
      observed = RunJobs.Observed.empty.modify(_.warnings).setTo(warnings)
    ),
    RunState.Running
  )

  test("a stall requires strictly more silence than the threshold, and schedules a retry from the check time"):
    val run = record(Vector.empty)
    val beat = Engine.Control.Beat(Checkpoint.Seq(3), started)
    val boundary = RunJobs.Stamp.after(started, Duration.ofMinutes(5))
    assertEquals(RunWatchdog.check(run, beat, boundary, policy), None)
    assertEquals(RunWatchdog.check(run, beat, RunJobs.Stamp.after(started, Duration.ofSeconds(-1)), policy), None)
    val now = RunJobs.Stamp.after(boundary, Duration.ofSeconds(1))
    val decision = RunWatchdog.check(run, beat, now, policy).getOrElse(fail("the silent step did not stall"))
    assertEquals(
      decision.halt,
      RunSteps.Halt.Pause(
        NonEmptyVector.one(
          RunWatchdog.Stalled(
            Checkpoint.Seq(3),
            RunWatchdog.Minutes(5L),
            RunWatchdog.Times(1),
            RunWatchdog.Maximum(3)
          )
        )
      )
    )
    assertEquals(decision.resumeAt, Some(RunJobs.Stamp.after(now, Duration.ofMinutes(10))))

  test("the maximum stall fails the same step, ignoring warning prefixes for other step numbers"):
    val run = record(
      Vector(
        RunJobs.Warning("stalled at step 30 (1x): another step"),
        RunJobs.Warning("stalled at step 3 (1x): first stall"),
        RunJobs.Warning("stalled at step 3 (2x): second stall")
      )
    )
    val decision = RunWatchdog
      .check(
        run,
        Engine.Control.Beat(Checkpoint.Seq(3), started),
        RunJobs.Stamp.after(started, Duration.ofMinutes(6)),
        policy
      )
      .getOrElse(fail("the repeated stall was not checked"))
    assertEquals(
      decision.halt,
      RunSteps.Halt.Fail(
        NonEmptyVector.one(
          RunWatchdog.Stalled(
            Checkpoint.Seq(3),
            RunWatchdog.Minutes(6L),
            RunWatchdog.Times(3),
            RunWatchdog.Maximum(3)
          )
        )
      )
    )
    assertEquals(decision.resumeAt, None)
    assertEquals(
      decision.warning,
      RunJobs.Warning("stalled at step 3 (3x): no sign of life for 6 min; its processes were killed")
    )

  test("a different step starts its own stall count"):
    val run = record(Vector.fill(3)(RunJobs.Warning("stalled at step 3 (1x): earlier step")))
    val decision = RunWatchdog
      .check(
        run,
        Engine.Control.Beat(Checkpoint.Seq(4), started),
        RunJobs.Stamp.after(started, Duration.ofMinutes(6)),
        policy
      )
      .getOrElse(fail("the new step was not checked"))
    assertEquals(
      decision.halt,
      RunSteps.Halt.Pause(
        NonEmptyVector.one(
          RunWatchdog.Stalled(
            Checkpoint.Seq(4),
            RunWatchdog.Minutes(6L),
            RunWatchdog.Times(1),
            RunWatchdog.Maximum(3)
          )
        )
      )
    )
