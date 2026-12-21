package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.Approval
import domain.automation.verified.lifecycle.ApprovalPhase

enum DecisionState(val phase: ApprovalPhase, val wire: Approval.State) derives CanEqual:
  case Open extends DecisionState(ApprovalPhase.Open, Approval.State("open"))
  case Approved extends DecisionState(ApprovalPhase.Approved, Approval.State("approved"))
  case Rejected extends DecisionState(ApprovalPhase.Rejected, Approval.State("rejected"))
  case Failed extends DecisionState(ApprovalPhase.Failed, Approval.State("failed"))

object DecisionState:
  def parsed(wire: Approval.State): Option[DecisionState] = values.find(_.wire == wire)

  private[approvals] def allows(from: DecisionState, to: DecisionState): Boolean =
    ApprovalPhase.allows(from = from.phase, to = to.phase)

  private[approvals] def settled(
      current: DecisionState,
      decision: ApprovalService.Decision,
      succeeded: Boolean
  ): DecisionState =
    val phase = ApprovalPhase.settles(
      current = current.phase,
      approved = decision == ApprovalService.Decision.Approve,
      succeeded = succeeded
    )
    phase match
      case ApprovalPhase.Open     => Open
      case ApprovalPhase.Approved => Approved
      case ApprovalPhase.Rejected => Rejected
      case ApprovalPhase.Failed   => Failed
