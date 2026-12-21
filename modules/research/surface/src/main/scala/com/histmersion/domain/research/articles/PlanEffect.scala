package com.histmersion
package domain.research.articles

import domain.automation.approvals.ApprovalService
import domain.automation.subjects.Proposal
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class PlanEffect(proposals: ApprovalService.Proposals) extends ApprovalEffect.Transactional:
  def subject: ApprovalEffect.Subject = ApprovalEffect.Subject("article-plan")
  def apply(
      record: ApprovalService.Record
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Subject(Proposal.Articles(plan)) if plan.goal == record.proposed.subject =>
        Right(ApprovalService.Result("approved — the seeding manager compiles the proposed articles"))
      case ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) | ApprovalService.Content.Subject(_) =>
        Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
    }
