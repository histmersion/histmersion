package com.histmersion
package domain.automation.approvals

import domain.automation.agents.{Checkpoint, RunApprovals, RunService}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*

final class RunApprovalStore(approvals: ApprovalService, opening: Option[RunApprovalStore.Opening] = None)
    extends RunApprovals:
  def open(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
      Creator
  ): Either[Problems, ApprovalService.Record] =
    requested(run, seq, proposed, RunApprovals.Mode.Configured)

  def manual(run: RunService.Record, seq: Checkpoint.Seq, proposed: ApprovalService.Proposed)(using
      Creator
  ): Either[Problems, ApprovalService.Record] =
    requested(run, seq, proposed, RunApprovals.Mode.Manual)

  private def requested(
      run: RunService.Record,
      seq: Checkpoint.Seq,
      proposed: ApprovalService.Proposed,
      mode: RunApprovals.Mode
  )(using Creator): Either[Problems, ApprovalService.Record] =
    val id = ApprovalRunFacts.id(run)
    approvals.forStep(id, seq).flatMap {
      case Some(record) => Right(record)
      case None         =>
        val named = proposed.modify(_.run).setTo(Some(id)).modify(_.seq).setTo(Some(seq))
        if mode == RunApprovals.Mode.Manual then approvals.open(named)
        else opening.fold(approvals.open(named))(_.open(run, named))
    }

  def ready(run: RunService.Record): Either[Problems, Boolean] =
    approvals.forRun(ApprovalRunFacts.id(run)).map { rows =>
      val waiting = rows.filter(_.proposed.seq.nonEmpty)
      waiting.nonEmpty && waiting.forall(_.state != DecisionState.Open)
    }

  def close(run: RunService.Record)(using Creator): Either[Problems, Unit] =
    approvals.closeForRun(ApprovalRunFacts.id(run), ApprovalService.Result("cancelled by person")).map(_ => ())

object RunApprovalStore:
  trait Opening:
    def open(run: RunService.Record, proposed: ApprovalService.Proposed)(using
        Creator
    ): Either[Problems, ApprovalService.Record]
