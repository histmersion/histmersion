package com.histmersion
package domain.automation.approvals

import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class ApprovalSettlement(
    proposals: ApprovalService.Proposals,
    effects: Vector[ApprovalEffect.Transactional],
    answers: Answers
) extends ApprovalService.Effects:
  def validate(record: ApprovalService.Record): Either[Problems, Unit] = proposals.read(record).map(_ => ())
  def apply(
      record: ApprovalService.Record
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
    effects
      .find(_.subject == ApprovalEffect.Subject.lift.carried(record.proposed.kind))
      .fold[Either[Problems, ApprovalService.Result]](
        Left(NonEmptyVector.one(ApprovalService.Refused.Unsupported(record.proposed.kind)))
      )(_(record))
  def failed(problems: Problems): ApprovalService.Result =
    ApprovalService.Result.lift.carried(
      ApprovalSettlement.Text.of(
        problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")
      )
    )

object ApprovalSettlement:
  private object Text extends Newtype[String, Pure]:
    private[ApprovalSettlement] def of(value: String): T = carry(value)
