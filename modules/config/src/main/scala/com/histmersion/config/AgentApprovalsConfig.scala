package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.automation.Approval

@movesTo(FeaturePlace.AutomationApprovals)
final case class AgentApprovalsConfig(
    statusChange: AgentApprovalsConfig.Gate,
    edges: AgentApprovalsConfig.Gate,
    articlePublish: AgentApprovalsConfig.Gate,
    articleFilter: AgentApprovalsConfig.Gate = AgentApprovalsConfig.Gate("manual"),
    articlePlan: AgentApprovalsConfig.Gate = AgentApprovalsConfig.Gate("manual"),
    goalPlan: AgentApprovalsConfig.Gate = AgentApprovalsConfig.Gate("manual"),
    auto: AutoApprovalsConfig = AutoApprovalsConfig()
) derives ConfigReader

object AgentApprovalsConfig:
  export Approval.Mode.Wire as Gate

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isChecked(raw: Gate): Boolean =
    val v = Option(raw).map(_.value).getOrElse("").trim.toLowerCase(java.util.Locale.ROOT)
    v == "auto" || v == "checked"
