package com.histmersion
package server

import domain.automation.agents.{RunService, RunState}
import domain.automation.autopilot.{AutoDecisions, AutopilotService}
import domain.automation.workflows.Housework
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final class DrainSettling(autopilot: AutopilotService, runs: RunService) extends Housework:
  def name: Housework.Name = Housework.Name("drain")
  def cadence: Housework.Cadence = Housework.Cadence.EachTick

  def due(facts: Housework.Facts): Housework.Due =
    if facts.drainage == AutoDecisions.Drainage.Draining then Housework.Due.Now else Housework.Due.Later

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    for
      found <- runs.listed
      queued = DrainSettling.Counts.of(found.count(_.state == RunState.Queued))
      running = DrainSettling.Counts.of(found.count(_.state == RunState.Running))
      record <- autopilot.settled(queued = queued, running = running)
    yield Housework.Done.Written(
      if record.drainage == AutoDecisions.Drainage.Drained then Housework.Note("drained: nothing is queued or running")
      else Housework.Note("draining: runs still queued or running")
    )

object DrainSettling:
  private object Counts extends Newtype[Int, Pure]:
    private[DrainSettling] def of(count: Int): AutoDecisions.Count = AutoDecisions.Count.lift.carried(carry(count))
