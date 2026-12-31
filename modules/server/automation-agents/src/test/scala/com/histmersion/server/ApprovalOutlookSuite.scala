package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import domain.automation.approvals.ApprovalService
import domain.automation.autopilot.{AutopilotPolicy, AutopilotService, CheckedDecisions, GoalPlanCheck}
import domain.automation.focus.GoalFocus
import domain.automation.subjects.Approval
import domain.kernel.problem.Problems
import util.database.SharedMemory

import munit.FunSuite

final class ApprovalOutlookSuite extends FunSuite:
  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def held(count: Wire.Count): ApprovalDigestTick.Held = new ApprovalDigestTick.Held:
    def forPerson: Either[Problems, Wire.Count] = Right(count)

  private def unfinished(count: AutopilotPolicy.Count): CheckedDecisions.Goals = new CheckedDecisions.Goals:
    def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]] = Right(None)
    def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]] =
      Right(Map.empty)
    def unfinished: Either[Problems, AutopilotPolicy.Count] = Right(count)

  private def autopilot(clock: AutopilotServiceContract.Ticking): AutopilotService =
    AutopilotService.InMemory(SharedMemory().cell(AutopilotService.Record.off), clock)

  test("the digest's outlook: held items, the last worklog digest, and goal plans offered while under the limit"):
    val clock = AutopilotServiceContract.Ticking()
    val pilot = autopilot(clock)
    val outlook =
      ApprovalOutlook(held(Wire.Count(2)), pilot, unfinished(AutopilotPolicy.Count(5)), AutopilotPolicy.Count(5))
    assertEquals(ok(outlook.heldForPerson), Wire.Count(2))
    assertEquals(ok(outlook.lastWritten), None)
    assertEquals(ok(outlook.goalPlansWait), None)
    val stamped = ok(pilot.stamped(AutopilotService.Cadence.Digest))
    assertEquals(ok(outlook.lastWritten), stamped.cadences.digest.map(Wire.At.lift.rewrapped(_)))

  test("goal plans wait, in the autopilot's words, once more goals with an approved plan are unfinished than allowed"):
    val clock = AutopilotServiceContract.Ticking()
    val outlook = ApprovalOutlook(
      held(Wire.Count(0)),
      autopilot(clock),
      unfinished(AutopilotPolicy.Count(6)),
      AutopilotPolicy.Count(5)
    )
    assertEquals(
      ok(outlook.goalPlansWait),
      Some(Wire.Word("waiting: 6 goals with an approved plan are unfinished (the limit is 5)"))
    )
    val unlimited =
      ApprovalOutlook(
        held(Wire.Count(0)),
        autopilot(clock),
        unfinished(AutopilotPolicy.Count(6)),
        AutopilotPolicy.Count(0)
      )
    assertEquals(ok(unlimited.goalPlansWait), None)
