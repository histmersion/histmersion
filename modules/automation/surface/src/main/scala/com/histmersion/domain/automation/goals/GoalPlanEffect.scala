package com.histmersion
package domain.automation.goals

import domain.automation.approvals.ApprovalService
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class GoalPlanEffect(proposals: ApprovalService.Proposals) extends ApprovalEffect.Transactional:
  def subject: ApprovalEffect.Subject = ApprovalEffect.Subject("goal-plan")
  def apply(
      record: ApprovalService.Record
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Plan(plan) if plan.goal == record.proposed.subject =>
        Right(ApprovalService.Result("approved — the run that proposed it continues and applies it"))
      case ApprovalService.Content.Plan(_) | ApprovalService.Content.Source(_) | ApprovalService.Content.Subject(_) =>
        Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
    }
