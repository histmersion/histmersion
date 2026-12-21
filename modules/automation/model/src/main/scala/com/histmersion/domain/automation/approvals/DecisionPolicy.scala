package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.{Approval, OpenWork}
import domain.automation.verified.lifecycle.ApprovalPhase

import java.time.Duration

final case class DecisionPolicy(
    automatic: Set[Approval.Kind],
    held: Set[Approval.Kind],
    authority: Set[Approval.Kind],
    autoWait: Option[Duration]
):
  def actor(kind: Approval.Kind): OpenWork.Actor =
    if ApprovalPhase.manualGate(manual = !automatic(kind), authority = authority(kind), checked = !held(kind)) then
      OpenWork.Actor.Agents
    else OpenWork.Actor.Owner

  def deadline(record: ApprovalService.Record): Option[ApprovalService.At] =
    Option
      .when(record.state == DecisionState.Open && automatic(record.proposed.kind))(autoWait)
      .flatten
      .map(wait => ApprovalService.At.after(record.created, wait))
