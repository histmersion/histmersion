package com.histmersion
package domain.automation.agents

import com.histmersion.server.agents.Codex

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

final case class GenSettings(
    agentMcpUrl: GenSettings.AgentMcpUrl,
    mcpUrl: Option[GenSettings.McpUrl],
    quotaUrl: GenSettings.QuotaUrl,
    claudeMod: GenSettings.ClaudeMod,
    interactiveMod: GenSettings.InteractiveMod,
    version: GenSettings.Version,
    codexToolOutputTokens: GenSettings.CodexToolOutputTokens = GenSettings.CodexToolOutputTokens(0),
    codexLeanBase: GenSettings.LeanBase = GenSettings.LeanBase.Full
)

object GenSettings:
  type AgentMcpUrl = AgentMcpUrl.T
  object AgentMcpUrl extends Newtype[String, Pure]
  type McpUrl = McpUrl.T
  object McpUrl extends Newtype[String, Pure]
  type QuotaUrl = QuotaUrl.T
  object QuotaUrl extends Newtype[String, Pure]
  enum ClaudeMod derives CanEqual:
    case On, Off
  object ClaudeMod extends TwoCases[ClaudeMod]:
    extension (claudeMod: ClaudeMod) def claudeMod: Boolean = claudeMod == On
  enum InteractiveMod derives CanEqual:
    case On, Off
  object InteractiveMod extends TwoCases[InteractiveMod]:
    extension (interactiveMod: InteractiveMod) def interactiveMod: Boolean = interactiveMod == On
  type Version = Version.T
  object Version extends Newtype[String, Pure]
  type CodexToolOutputTokens = CodexToolOutputTokens.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object CodexToolOutputTokens extends Newtype[Int, Pure]
  enum LeanBase derives CanEqual:
    case Lean, Full
  object LeanBase extends TwoCases[LeanBase]:
    extension (codexLeanBase: LeanBase) def codexLeanBase: Boolean = codexLeanBase == Lean
