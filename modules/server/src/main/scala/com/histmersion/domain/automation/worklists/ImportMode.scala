package com.histmersion
package domain.automation.worklists

import com.histmersion.lint.{tolerated, LintRule}

private[worklists] enum ImportMode derives CanEqual:
  case Replace, Append

private[worklists] object ImportMode:
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def of(replace: Boolean): ImportMode = if replace then Replace else Append
