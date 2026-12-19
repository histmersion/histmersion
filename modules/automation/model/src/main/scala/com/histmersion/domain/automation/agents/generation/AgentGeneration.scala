package com.histmersion
package domain.automation.agents.generation

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class AgentGeneration(
    agentMcp: AgentGeneration.Url,
    mcp: Option[AgentGeneration.Url],
    quota: AgentGeneration.Url,
    claudeMod: AgentGeneration.Mod,
    interactiveMod: AgentGeneration.Mod,
    codexToolOutputTokens: AgentGeneration.Tokens,
    codexBase: AgentGeneration.CodexBase,
    homepage: AgentGeneration.Url,
    author: AgentGeneration.Author,
    opencodeSchema: AgentGeneration.Url
)

object AgentGeneration:
  def pluginVersion: Version = Version("0.3.0")

  final case class Served(publicUrl: Url, agentMcp: Url)

  def served(
      at: Served,
      claudeMod: Mod,
      interactiveMod: Mod,
      codexToolOutputTokens: Tokens,
      codexBase: CodexBase,
      homepage: Url,
      author: Author,
      opencodeSchema: Url
  ): AgentGeneration =
    val public = at.publicUrl.text.stripSuffix("/")
    val agentMcp = Some(at.agentMcp.text.trim).filter(_.nonEmpty).getOrElse(s"$public/mcp/agent")
    AgentGeneration(
      agentMcp = Url.of(agentMcp),
      mcp = Some(Url.of(s"$public/mcp")),
      quota = Url.of(s"$public/api/agents/quota/claude"),
      claudeMod = claudeMod,
      interactiveMod = interactiveMod,
      codexToolOutputTokens = codexToolOutputTokens,
      codexBase = codexBase,
      homepage = homepage,
      author = author,
      opencodeSchema = opencodeSchema
    )

  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    private[AgentGeneration] def of(raw: String): Url = carry(raw)
    extension (url: Url) private[generation] def text: String = unwrap(url)

  type Author = Author.T
  object Author extends Newtype[String, Pure]:
    extension (author: Author) private[generation] def text: String = unwrap(author)

  type Tokens = Tokens.T
  object Tokens extends Newtype[Int, Pure]:
    extension (tokens: Tokens) private[generation] def count: Int = unwrap(tokens)

  type Version = Version.T
  object Version extends Newtype[String, Pure]:
    private[generation] def of(definitions: Canonical.Hash): Version =
      carry(s"${unwrap(pluginVersion)}+${definitions.text.take(12)}")
    extension (version: Version) private[generation] def text: String = unwrap(version)

  enum Mod derives CanEqual:
    case On, Off

  enum AtStart derives CanEqual:
    case Generate, Leave

  enum CodexBase derives CanEqual:
    case Lean, Full

  object CodexBase:
    def configured(written: Instructions): CodexBase =
      if written.text.trim.equalsIgnoreCase("builtin") then Full else Lean

  type Instructions = Instructions.T
  object Instructions extends Newtype[String, Pure]:
    extension (written: Instructions) private[AgentGeneration] def text: String = unwrap(written)
