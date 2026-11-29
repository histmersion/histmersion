package com.histmersion
package domain.automation.agents

import com.histmersion.domain.automation.workflows.ToolName
import io.netty.handler.codec.http.*
import io.github.iltotore.iron.constraint.any.Pure

final case class RunGrant(
    token: RunGrant.Token,
    agent: RunGrant.Agent,
    tools: List[ToolName],
    run: Option[RunGrant.Run],
    step: Option[RunGrant.Step],
    expiresAt: RunGrant.ExpiresAt
)

object RunGrant:
  type Token = Token.T
  object Token extends Newtype[String, Pure]
  type Agent = Agent.T
  object Agent extends Newtype[String, Pure]
  type Run = Run.T
  object Run extends Newtype[String, Pure]
  type Step = Step.T
  object Step extends Newtype[Int, Pure]
  type ExpiresAt = ExpiresAt.T
  object ExpiresAt extends Newtype[Long, Pure]
