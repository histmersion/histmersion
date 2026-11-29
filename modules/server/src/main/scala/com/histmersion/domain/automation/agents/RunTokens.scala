package com.histmersion
package domain.automation.agents

import io.netty.handler.codec.http.*

import java.util.concurrent.ConcurrentHashMap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final class RunTokens(using wallClock: java.time.Clock):
  private val grants = ConcurrentHashMap[RunGrant.Token, RunGrant]()
  private val random = java.security.SecureRandom()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def issue(
      agent: AgentDef,
      scope: Option[RunScope],
      ttlMillis: RunTokens.TtlMillis,
      now: PlanQuotaRepo.EpochMillis = PlanQuotaRepo.EpochMillis(wallClock.millis())
  ): RunGrant =
    val bytes = new Array[Byte](32)
    random.nextBytes(bytes)
    val token = RunGrant.Token("hmrt_" + bytes.map(b => f"$b%02x").mkString)
    val g =
      RunGrant(
        token,
        RunGrant.Agent(agent.name.value),
        agent.tools,
        scope.map(s => s.run),
        scope.map(s => s.step),
        RunGrant.ExpiresAt(now.value + math.max(1000L, ttlMillis.value))
      )
    val _ = grants.put(token, g)
    prune(now)
    g

  def revoke(token: RunTokens.Token): Unit = { val _ = grants.remove(token) }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def check(
      token: RunTokens.Token,
      now: PlanQuotaRepo.EpochMillis = PlanQuotaRepo.EpochMillis(wallClock.millis())
  ): Option[RunGrant] =
    Option(grants.get(token)).flatMap { g =>
      if g.expiresAt.value > now.value then Some(g)
      else
        revoke(token)
        None
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bearer(
      header: String,
      now: PlanQuotaRepo.EpochMillis = PlanQuotaRepo.EpochMillis(wallClock.millis())
  ): Option[RunGrant] =
    Option(header)
      .map(_.trim)
      .filter(_.startsWith("Bearer "))
      .map(_.stripPrefix("Bearer ").trim)
      .flatMap(t => check(RunGrant.Token(t), now))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def prune(now: PlanQuotaRepo.EpochMillis): Unit = grants.values().removeIf(_.expiresAt.value <= now.value)

object RunTokens:
  export RunGrant.Token
  type TtlMillis = TtlMillis.T
  object TtlMillis extends Newtype[Long, Pure]

  val Path = "/mcp/agent"

  val QuotaPath = "/api/agents/quota/claude"

  def isAgentPath(path: String): Boolean = path == Path || path.startsWith(Path + "/")
