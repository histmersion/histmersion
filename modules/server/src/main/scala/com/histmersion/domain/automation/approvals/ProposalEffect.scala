package com.histmersion
package domain.automation.approvals
import com.histmersion.util.problem.{Problem, Problems}
import com.histmersion.domain.Creator

trait ProposalEffect:
  def proposal(payload: ApprovalEffects.Payload): Option[Creator.New ?=> Either[Problems, String]]
