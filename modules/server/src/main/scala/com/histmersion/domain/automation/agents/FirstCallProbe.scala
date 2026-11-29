package com.histmersion
package domain.automation.agents

import sttp.ai.core.agent.*
import sttp.shared.Identity

import scala.concurrent.duration.*
import com.histmersion.lint.{tolerated, LintRule}

final private[histmersion] class FirstCallProbe extends AgentInterceptor[Identity]:
  private val state =
    java.util.concurrent.atomic.AtomicReference[Option[Option[AgentRepo.StepRecord.FirstCallTokens]]](None)

  def tokens: Option[AgentRepo.StepRecord.FirstCallTokens] = state.get().flatten

  def report(tokens: Option[AgentRepo.StepRecord.FirstCallTokens]): Unit = state.set(Some(tokens))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def aroundLlmCall(ctx: LlmCallContext)(next: => Identity[AgentResponse]): Identity[AgentResponse] =
    val r = next
    val _ = state.compareAndSet(
      None,
      Some(r.usage.map(_.inputTokens.value).filter(_ > 0).map(AgentRepo.StepRecord.FirstCallTokens(_)))
    )
    r

private[histmersion] object FirstCallProbe:

  def report(
      interceptors: List[AgentInterceptor[Identity]],
      tokens: Option[AgentRepo.StepRecord.FirstCallTokens]
  ): Unit =
    interceptors.foreach { case p: FirstCallProbe => p.report(tokens); case _ => () }
