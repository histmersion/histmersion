package com.histmersion
package domain.automation.agents

import sttp.ai.core.agent.*
import sttp.shared.Identity

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure

final case class LlmCall[Out](
    system: LlmCall.System,
    user: LlmCall.User,
    tools: List[AgentTool[Identity, ?]],
    schema: ResponseSchema[Out],
    maxIterations: LlmCall.MaxIterations,
    maxTokens: LlmCall.MaxTokens,
    interceptors: List[AgentInterceptor[Identity]] = Nil,
    agent: Option[AgentDef] = None,
    scope: Option[RunScope] = None
)

object LlmCall:
  type System = System.T
  object System extends Newtype[String, Pure]
  type User = User.T
  object User extends Newtype[String, Pure]
  type MaxIterations = MaxIterations.T
  object MaxIterations extends Newtype[Int, Pure]
  type MaxTokens = MaxTokens.T
  object MaxTokens extends Newtype[Int, Pure]
