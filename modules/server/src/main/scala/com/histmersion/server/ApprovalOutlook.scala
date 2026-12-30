package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import domain.automation.approvals.ApprovalControllers
import domain.automation.autopilot.{AutopilotControllers, AutopilotPolicy, AutopilotService, CheckedDecisions}
import domain.kernel.problem.Problems

final class ApprovalOutlook(
    held: ApprovalDigestTick.Held,
    autopilot: AutopilotService,
    goals: CheckedDecisions.Goals,
    most: AutopilotPolicy.Count
) extends ApprovalControllers.Outlook:
  def heldForPerson: Either[Problems, Wire.Count] = held.forPerson

  def lastWritten: Either[Problems, Option[Wire.At]] =
    autopilot.current.map(_.cadences.digest.map(Wire.At.lift.rewrapped(_)))

  def goalPlansWait: Either[Problems, Option[Wire.Word]] =
    goals.unfinished.map(unfinished =>
      AutopilotControllers.goalPlansWait(unfinished = unfinished, most = most).map(Wire.Word.lift.rewrapped(_))
    )
