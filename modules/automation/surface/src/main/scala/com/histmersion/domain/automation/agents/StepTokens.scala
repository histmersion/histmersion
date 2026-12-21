package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.principal.Principal
import kernel.Secret
import operations.grant.Authorizer

import java.time.Duration

final class StepTokens(tokens: RunTokens, authorizer: Authorizer, grace: RunToken.Grace):
  def lending[A](
      starter: Principal,
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      limit: Duration
  )(work: Secret[RunToken.Text] => A): A =
    val token = tokens.issued(definition, step, LentTools.readable(authorizer, starter), grace.after(limit))
    try work(token)
    finally tokens.revoked(step)
