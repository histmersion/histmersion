package com.histmersion
package domain.automation.approvals

import domain.automation.agents.RunService
import domain.automation.subjects.Approval
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

final class ApprovalOpening(
    approvals: ApprovalService,
    settlement: ApprovalService.Effects,
    authorizer: Authorizer,
    policy: Live[DecisionPolicy]
) extends RunApprovalStore.Opening:
  def open(run: RunService.Record, proposed: ApprovalService.Proposed)(using
      Creator
  ): Either[Problems, ApprovalService.Record] =
    if RunJobs.Origin.mode(run.row.specification.origin) != RunJobs.Origin.Mode.Manual then approvals.open(proposed)
    else
      run.row.starter match
        case None | Some(Principal.Anonymous) => approvals.open(proposed)
        case Some(principal)                  =>
          val permitted = authorizer.permitted(principal).map(_.name).toSet
          val required =
            if proposed.kind == Approval.Kind("status-change") || proposed.kind == Approval.Kind("edge") then
              Grant.LibraryWrite.name
            else Grant.ResearchWrite.name
          if !permitted(Grant.ResearchWrite.name) || !permitted(required) then approvals.open(proposed)
          else
            authorizer
              .lend(Grant.ResearchWrite, principal) {
                approvals.propose(proposed, policy.current.modify(_.authority).setTo(Set(proposed.kind)))(settlement)
              }
              .flatten
