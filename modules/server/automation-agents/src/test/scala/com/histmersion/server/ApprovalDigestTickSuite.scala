package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, AutopilotService, Housekeeper}
import domain.automation.workflows.Housework
import domain.automation.worklists.QueueItem
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedMemory
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration

final class ApprovalDigestTickSuite extends FunSuite:

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def composed: AgentsComposition =
    TestAgentsComposition(TestAgentDefaults.bundled, Vector.empty, TestAgentDefaults.owner)

  private def lines(composition: AgentsComposition): Vector[String] =
    ok(composition.queues.listed(QueueItem.List.Log)).map(item => Lines.raw(item.text))

  test("the digest goes to the worklog once a UTC day after its hour"):
    val clock = AutopilotServiceContract.Ticking()
    val composition = composed
    val autopilot = AutopilotService.InMemory(SharedMemory().cell(AutopilotService.Record.off), clock)
    val tick = ApprovalDigestTick(
      composition.approvalControllers,
      composition.queues,
      ApprovalDigestTick.Held.none,
      Live.fixed(AutopilotPolicy.Hour(10)),
      clock
    )
    val keeper = Housekeeper(autopilot, Vector(tick), Housework.Busy.never, clock)
    assertEquals(ok(keeper.round), Vector.empty)
    clock.advance(Duration.ofHours(1))
    assertEquals(ok(keeper.round).size, 1)
    assertEquals(lines(composition), Vector("approval digest: nothing waits for a person"))
    assert(ok(autopilot.current).cadences.digest.nonEmpty)
    clock.advance(Duration.ofHours(10))
    assertEquals(ok(keeper.round), Vector.empty)
    clock.advance(Duration.ofHours(14))
    assertEquals(ok(keeper.round).size, 1)
    assertEquals(lines(composition).count(_.startsWith("approval digest:")), 2)

  test("a negative digest hour never writes, and the tick does not depend on the switch or a drain"):
    val clock = AutopilotServiceContract.Ticking()
    val composition = composed
    val never = ApprovalDigestTick(
      composition.approvalControllers,
      composition.queues,
      ApprovalDigestTick.Held.none,
      Live.fixed(AutopilotPolicy.Hour(-1)),
      clock
    )
    val due =
      ApprovalDigestTick(
        composition.approvalControllers,
        composition.queues,
        ApprovalDigestTick.Held.none,
        Live.fixed(AutopilotPolicy.Hour(0)),
        clock
      )
    val facts = Housework.Facts(
      now = AutopilotService.At.now(clock),
      last = None,
      switch = AutopilotService.Switch.Off,
      drainage = AutoDecisions.Drainage.Draining,
      quiet = Housework.Quiet.Idle
    )
    assertEquals(never.due(facts), Housework.Due.Later)
    assertEquals(due.due(facts), Housework.Due.Now)
    val _ = ok(due.run(facts))
    assertEquals(lines(composition), Vector("approval digest: nothing waits for a person"))

  test("the digest counts the manager items held for a person"):
    val clock = AutopilotServiceContract.Ticking()
    val composition = composed
    val held = new ApprovalDigestTick.Held:
      def forPerson: Either[Problems, Wire.Count] = Right(Wire.Count(2))
    val tick = ApprovalDigestTick(
      composition.approvalControllers,
      composition.queues,
      held,
      Live.fixed(AutopilotPolicy.Hour(0)),
      clock
    )
    val facts = Housework.Facts(
      now = AutopilotService.At.now(clock),
      last = None,
      switch = AutopilotService.Switch.On,
      drainage = AutoDecisions.Drainage.Working,
      quiet = Housework.Quiet.Idle
    )
    val _ = ok(tick.run(facts))
    assertEquals(lines(composition).size, 1)
    assert(lines(composition).forall(_.contains("2 manager item(s) held for a person")), lines(composition).toString)

  private object Lines extends Newtype[String, Pure]:
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))
