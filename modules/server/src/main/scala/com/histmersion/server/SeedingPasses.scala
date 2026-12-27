package com.histmersion
package server

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, AutopilotService}
import domain.automation.subjects.Goal
import domain.automation.workflows.Housework
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.library.managers.GoalSeeding
import operations.grant.{Authorizer, Grant}

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

final class SeedingPasses extends Housework:
  private val waiting = LinkedBlockingQueue[AutopilotService.At]()
  private val pending = AtomicBoolean(false)

  def name: Housework.Name = Housework.Name("seed-before-plan")
  def cadence: Housework.Cadence = Housework.Cadence.EachTick

  def due(facts: Housework.Facts): Housework.Due =
    if facts.switch == AutopilotService.Switch.Off || facts.drainage != AutoDecisions.Drainage.Working then
      Housework.Due.Later
    else if pending.get() then Housework.Due.Waits(Housework.Note("the seeding of sourceless goals is still running"))
    else Housework.Due.Now

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    if pending.compareAndSet(false, true) then
      val _ = waiting.add(facts.now)
      Right(Housework.Done.Enqueued(Housework.Note("seeding of sourceless goals started")))
    else Right(Housework.Done.Written(Housework.Note("the seeding of sourceless goals is still running")))

  def serve(work: SeedingPasses.Work^): Unit =
    while true do next(work)

  def next(work: SeedingPasses.Work^): Unit =
    val now = waiting.take()
    try work.seeded(now)
    finally pending.set(false)

object SeedingPasses:
  trait Work extends SharedCapability:
    def seeded(now: AutopilotService.At): Unit

  trait Failures extends SharedCapability:
    def failed(problems: Problems): Unit
    def unswept(goal: Goal.Slug, problems: Problems): Unit

  final class Seeds(seeding: GoalSeeding, authorizer: Authorizer, failures: Failures) extends Work:
    def seeded(now: AutopilotService.At): Unit =
      authorizer
        .lend(Grant.LibraryWrite, Principal.System(SystemRole.LibraryHousework)) {
          seeding.seeded(AutopilotPolicy.At.lift.rewrapped(now))(using GoalSeeding.creator)
        }
        .flatten
        .fold(
          failures.failed,
          _.foreach {
            case GoalSeeding.Seeded.Swept(_)                => ()
            case GoalSeeding.Seeded.Unswept(goal, problems) => failures.unswept(goal, problems)
          }
        )
