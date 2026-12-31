package com.histmersion
package server

import domain.automation.agents.Checkpoint
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.subjects.{AgentRun, Approval}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.database.DatabaseProblem
import util.nonempty.NonEmptyVector

final class HistoryRefused(inner: ApprovalService) extends ApprovalService:
  def open(proposed: ApprovalService.Proposed)(using Creator): Either[Problems, ApprovalService.Record] =
    inner.open(proposed)
  def propose(proposed: ApprovalService.Proposed, policy: DecisionPolicy)(effects: ApprovalService.Effects)(using
      Granted[Permission.ResearchWrite],
      Creator
  ): Either[Problems, ApprovalService.Record] = inner.propose(proposed, policy)(effects)
  def found(id: Approval.Id): Either[Problems, ApprovalService.Record] = inner.found(id)
  def snapshot: Either[Problems, Vector[ApprovalService.Record]] =
    Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
  def outlines: Either[Problems, Vector[ApprovalService.Outline]] =
    Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
  def chosen(ids: Set[Approval.Id]): Either[Problems, Vector[ApprovalService.Record]] = inner.chosen(ids)
  def pending(since: ApprovalService.At): Either[Problems, Vector[ApprovalService.Record]] = inner.pending(since)
  def tally: Either[Problems, ApprovalService.Tally] = inner.tally
  def forRun(run: AgentRun.Id): Either[Problems, Vector[ApprovalService.Record]] = inner.forRun(run)
  def forStep(run: AgentRun.Id, seq: Checkpoint.Seq): Either[Problems, Option[ApprovalService.Record]] =
    inner.forStep(run, seq)
  def decide(id: Approval.Id, decision: ApprovalService.Decision, note: Option[ApprovalService.Note])(
      effects: ApprovalService.Effects
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Record] =
    inner.decide(id, decision, note)(effects)
  def closeForRun(run: AgentRun.Id, why: ApprovalService.Result)(using
      Creator
  ): Either[Problems, Vector[ApprovalService.Record]] = inner.closeForRun(run, why)
