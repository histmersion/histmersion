package com.histmersion
package domain

import com.histmersion.domain.automation.Approval
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}
@movesTo(FeaturePlace.AutomationApprovals)
object ApprovalModes:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def configured(raw: Approval.Mode.Wire): Approval.Mode = Approval.Mode.parse(raw).getOrElse(Approval.Mode.Manual)
