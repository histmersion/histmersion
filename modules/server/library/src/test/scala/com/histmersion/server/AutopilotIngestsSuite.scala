package com.histmersion
package server

import api.automation.autopilot.AutopilotInfo
import domain.automation.autopilot.AutopilotControllers
import domain.automation.managers.Manager
import domain.automation.subjects.{Autopilot, SubjectService, SubjectState}
import domain.library.acquisition.Recheck
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, ZoneOffset}

final class AutopilotIngestsSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(TestComposition.clock.instant(), ZoneOffset.UTC)

  private def schedule(cap: Autopilot.Count): Recheck.Schedule = Recheck.Schedule(
    enabled = Autopilot.Enabled(literal = true),
    managers = Autopilot.Enabled(literal = true),
    every = Duration.ofMinutes(10),
    share = Recheck.Percent(20),
    ingestCap = cap,
    backlogShare = Autopilot.Share(0.0),
    ingestCeiling = Autopilot.Count(100)
  )

  private def ingested(today: Int, earlier: Int): SubjectService =
    val now = Autopilot.Time.lift.rewrapped(Manager.Time.at(clock))
    val yesterday = Autopilot.Time.lift.rewrapped(Manager.Time.at(Clock.offset(clock, Duration.ofDays(-1))))
    SubjectService.InMemory(
      SharedState(
        SubjectState.empty.modify(_.ingested).setTo(Vector.fill(today)(now) ++ Vector.fill(earlier)(yesterday))
      )
    )

  test("today's ingests count only today's, against the shared daily cap the re-check schedule sets"):
    val found =
      AutopilotIngests(ingested(today = 3, earlier = 2), Live.fixed(schedule(Autopilot.Count(20))), clock).today
    assertEquals(
      found,
      Right(AutopilotControllers.Ingested(Autopilot.Count(3), Autopilot.Count(20), Autopilot.Count(0)))
    )

  test("no cap is shown as none, and the answer's line says so"):
    val found =
      AutopilotIngests(ingested(today = 1, earlier = 0), Live.fixed(schedule(Autopilot.Count(0))), clock).today
    assertEquals(found.map(_.cap), Right(Autopilot.Count(0)))
    val line = AutopilotInfo
      .markdown(
        AutopilotInfo(
          mode = AutopilotInfo.Mode("working"),
          changedBy = None,
          changedAt = None,
          drainSince = None,
          drainedAt = None,
          paused = Vector.empty,
          cadences = Vector.empty,
          decisions = Vector.empty,
          goalPlans = AutopilotInfo.Text("allowed"),
          digestHour = AutopilotInfo.Count(7),
          goals = Vector.empty,
          ingests = AutopilotInfo.Ingests(AutopilotInfo.Count(1), AutopilotInfo.Count(0), AutopilotInfo.Count(4))
        )
      )
      .shown
    assert(line.contains("legal open-access ingests today: 1; 4 waiting to be ingested"), line)
