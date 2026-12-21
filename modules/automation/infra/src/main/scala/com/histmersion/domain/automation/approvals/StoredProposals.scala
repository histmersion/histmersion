package com.histmersion
package domain.automation.approvals

import domain.automation.stored.{AdditionalProposal, WorkProposal}
import domain.automation.subjects.Approval
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class StoredProposals extends ApprovalService.Proposals:
  def read(record: ApprovalService.Record): Either[Problems, ApprovalService.Content] =
    val kind = record.proposed.kind
    val document = StoredProposals.Text.read(record.proposed.payload)
    val parsed =
      if kind == Approval.Kind("status-change") || kind == Approval.Kind("edge") then
        WorkProposal.proposal(document).filter(_.kind == kind).map(ApprovalService.Content.Source(_))
      else if kind == Approval.Kind("goal-plan") then WorkProposal.plan(document).map(ApprovalService.Content.Plan(_))
      else AdditionalProposal.read(kind, document).map(ApprovalService.Content.Subject(_))
    parsed.toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))

object StoredProposals:
  private object Text extends Newtype[String, Pure]:
    private[StoredProposals] def read(payload: ApprovalService.Payload): String = unwrap(lift.carried(payload))
