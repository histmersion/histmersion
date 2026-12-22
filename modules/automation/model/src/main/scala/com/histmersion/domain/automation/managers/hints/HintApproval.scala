package com.histmersion
package domain.automation.managers.hints

import domain.automation.approvals.ApprovalService
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final class HintApproval(book: HintBook) extends ApprovalEffect.Transactional:
  def subject: ApprovalEffect.Subject = ApprovalEffect.Subject.lift.rewrapped(HintBook.kind)

  def apply(
      record: ApprovalService.Record
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
    book.approved(record).map(HintApproval.Text.result)

object HintApproval:
  private object Text extends Newtype[String, Pure]:
    private[HintApproval] def result(applied: HintBook.Applied): ApprovalService.Result =
      ApprovalService.Result.lift.carried(
        carry(s"applied: ${HintBook.Count.text(applied.count)} change(s) on the manager")
      )
