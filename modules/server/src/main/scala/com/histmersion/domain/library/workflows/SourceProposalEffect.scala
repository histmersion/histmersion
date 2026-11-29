package com.histmersion
package domain.library.workflows

import com.histmersion.domain.Proposal
import com.histmersion.domain.KernelTransformers.patch
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.automation.approvals.ProposalEffect
import com.histmersion.domain.library.sources.SourcesControllers
import com.histmersion.domain.automation.approvals.ApprovalEffects
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

/** What approving a source's proposal (a status or an edge an agent proposed) does: the patch it carries, through the
  * sources' own controllers, exactly as a person would send it.
  */
final class SourceProposalEffect(sources: => SourcesControllers, proposals: Checkpointed[Proposal])
    extends ProposalEffect:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def proposal(payload: ApprovalEffects.Payload): Option[Creator.New ?=> Either[Problems, String]] =
    proposals
      .read(payload.checkpoint)
      .toOption
      .map[Creator.New ?=> Either[Problems, String]](p =>
        sources
          .patch(p.citekey, p.patch)
          .left
          .map(e => e.problems)
          .map(_ => p.describe.value)
      )
