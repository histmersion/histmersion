package com.histmersion
package domain.automation.workflows

import domain.automation.approvals.ApprovalService
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ApprovalEffect:
  def subject: ApprovalEffect.Subject

object ApprovalEffect:
  trait Transactional extends ApprovalEffect:
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result]

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]
