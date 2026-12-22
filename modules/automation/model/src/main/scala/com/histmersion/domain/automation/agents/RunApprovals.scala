package com.histmersion
package domain.automation.agents

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.subjects.Approval
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait RunApprovals:
  def open(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
      Creator
  ): Either[Problems, ApprovalService.Record]
  def manual(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
      Creator
  ): Either[Problems, ApprovalService.Record]
  def ready(run: RunService.Record): Either[Problems, Boolean]
  def close(run: RunService.Record)(using Creator): Either[Problems, Unit]

object RunApprovals:
  enum Mode derives CanEqual:
    case Configured, Manual

  type Approved = Approved.T
  object Approved extends Newtype[Boolean, Pure]:
    def yes: Approved = Approved(literal = true)
    def no: Approved = Approved(literal = false)
    def of(state: DecisionState): Approved = carry(state == DecisionState.Approved)

  final case class Decided(approved: Approved, approval: Option[Approval.Id], note: Option[ApprovalService.Note])
      derives CanEqual
