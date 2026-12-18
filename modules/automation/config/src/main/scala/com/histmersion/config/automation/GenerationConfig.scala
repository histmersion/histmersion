package com.histmersion
package config.automation

import domain.automation.agents.generation.AgentGeneration
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class GenerationConfig(server: GenerationConfig.Server, agents: GenerationConfig.Agents) derives ConfigReader

object GenerationConfig:
  final case class Server(publicUrl: AgentGeneration.Url) derives ConfigReader
  final case class ClaudeCode(mcpUrl: AgentGeneration.Url) derives ConfigReader
  final case class Codex(toolOutputTokens: AgentGeneration.Tokens, baseInstructions: AgentGeneration.Instructions)
      derives ConfigReader
  final case class Providers(claudeCode: ClaudeCode, codex: Codex) derives ConfigReader
  final case class Runtimes(
      claudeMod: Boolean,
      interactiveMod: Boolean,
      pluginHomepage: AgentGeneration.Url,
      pluginAuthor: AgentGeneration.Author,
      opencodeSchema: AgentGeneration.Url
  ) derives ConfigReader
  final case class Agents(providers: Providers, runtimes: Runtimes) derives ConfigReader
  final case class Root(histmersion: GenerationConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, AgentGeneration] =
    ConfigReader[Root].from(root.root).map { read =>
      val runtimes = read.histmersion.agents.runtimes
      val providers = read.histmersion.agents.providers
      AgentGeneration.served(
        AgentGeneration.Served(publicUrl = read.histmersion.server.publicUrl, agentMcp = providers.claudeCode.mcpUrl),
        claudeMod = if runtimes.claudeMod then AgentGeneration.Mod.On else AgentGeneration.Mod.Off,
        interactiveMod = if runtimes.interactiveMod then AgentGeneration.Mod.On else AgentGeneration.Mod.Off,
        codexToolOutputTokens = providers.codex.toolOutputTokens,
        codexBase = AgentGeneration.CodexBase.configured(providers.codex.baseInstructions),
        homepage = runtimes.pluginHomepage,
        author = runtimes.pluginAuthor,
        opencodeSchema = runtimes.opencodeSchema
      )
    }
