package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class StallsLawSuite extends FunSuite:
  import StallsLawSuite.*

  test("#128: every block reason projects onto its goal with an unblocking action, and every stall code has one"):
    val reasons = Vector(
      Pass.Why.Budget,
      Pass.Why.Starved,
      Pass.Why.Draining,
      Pass.Why.WaitsFor,
      Pass.Why.ArticlesInProgress,
      Pass.Why.UnfinishedGoals,
      Pass.Why.PoolFull(Pass.Pool("plan")),
      Pass.Why.ManagerFull(Manager.Id("review")),
      Pass.Why.NoPlaceFree,
      Pass.Why.Busy
    )
    val idle = goal("rome")
    reasons.foreach { why =>
      val code = Stalls.classify(idle, Vector(why), Pass.Drain.Working)
      assertEquals(code, Stalls.Code.Waiting(why))
      assertEquals(Stalls.unblock(code), Stalls.waiting(why))
    }
    val codes = Vector(
      Stalls.Code.Person(Snapshot.Count(1)),
      Stalls.Code.Draining,
      Stalls.Code.Paused(Vector(Manager.Id("seed:rome"))),
      Stalls.Code.Failed(Snapshot.Count(2)),
      Stalls.Code.NoWork
    )
    assertEquals(
      codes.map(Stalls.unblock),
      Vector(
        Stalls.Unblock.Decide,
        Stalls.Unblock.Undrain,
        Stalls.Unblock.Resume,
        Stalls.Unblock.Retry,
        Stalls.Unblock.AddWork
      )
    )

  test("#121: one deterministic reason, a person first, then the drain, a pause, the queue, a failure, no work"):
    val paused = goal("rome").modify(_.paused).setTo(Vector(Manager.Id("seed:rome")))
    val waiting = paused.modify(_.waitingPerson).setTo(Snapshot.Count(1))
    assertEquals(
      Stalls.classify(waiting, Vector(Pass.Why.Busy), Pass.Drain.Draining),
      Stalls.Code.Person(Snapshot.Count(1))
    )
    assertEquals(Stalls.classify(paused, Vector.empty, Pass.Drain.Draining), Stalls.Code.Draining)
    assertEquals(Stalls.classify(paused, Vector(Pass.Why.Busy), Pass.Drain.Working), Stalls.Code.Paused(paused.paused))
    val failed = goal("rome").modify(_.failed).setTo(Snapshot.Count(1))
    assertEquals(Stalls.classify(failed, Vector.empty, Pass.Drain.Working), Stalls.Code.Failed(Snapshot.Count(1)))
    assertEquals(
      Stalls.classify(failed.modify(_.open).setTo(Snapshot.Count(1)), Vector.empty, Pass.Drain.Working),
      Stalls.Code.NoWork
    )

  test("a goal stalls only after the days pass with nothing running; its creation counts as progress"):
    val snapshot = Snapshot(
      at = time("2026-12-10T00:00:00Z"),
      candidates = Vector.empty,
      occupied = Pass.Places.none,
      managerBusy = Map.empty,
      managerCaps = Map.empty,
      recent = Vector.empty,
      drain = Pass.Drain.Working,
      goals = Vector(
        goal("fresh").modify(_.created).setTo(time("2026-12-09T00:00:00Z")),
        goal("old"),
        goal("busy").modify(_.running).setTo(Snapshot.Count(1)),
        goal("moved").modify(_.lastProgress).setTo(Some(time("2026-12-09T12:00:00Z")))
      ),
      poolCaps = Map.empty,
      poolBusy = Map.empty
    )
    val report = Stalls.report(snapshot, Map(Goal.Slug("old") -> Vector(Pass.Why.NoPlaceFree)), Stalls.Days(3))
    assertEquals(
      report.stalls,
      Vector(
        Stalls.Stall(
          Goal.Slug("old"),
          Stalls.Days(9),
          Stalls.Code.Waiting(Pass.Why.NoPlaceFree),
          Stalls.Unblock.WaitForPlace
        )
      )
    )

object StallsLawSuite:
  def time(raw: String): Manager.Time = Manager.Time.stamped(Instant.parse(raw))

  def goal(slug: String): Snapshot.GoalState = Snapshot.GoalState(
    goal = Named.slug(slug),
    created = time("2026-12-01T00:00:00Z"),
    lastProgress = None,
    paused = Vector.empty,
    waitingPerson = Snapshot.Count.none,
    failed = Snapshot.Count.none,
    open = Snapshot.Count.none,
    running = Snapshot.Count.none
  )

  private object Named extends Newtype[String, Pure]:
    def slug(raw: String): Goal.Slug = Goal.Slug.lift.carried(carry(raw))
