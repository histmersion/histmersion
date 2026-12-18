package com.histmersion
package server

import config.automation.GenerationConfig
import domain.automation.agents.generation.AgentGeneration

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class GenerationConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf").resolve()

  private def expected(agentMcp: AgentGeneration.Url): AgentGeneration =
    AgentGeneration.served(
      AgentGeneration.Served(publicUrl = AgentGeneration.Url("http://localhost:8000"), agentMcp = agentMcp),
      claudeMod = AgentGeneration.Mod.On,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = AgentGeneration.Tokens(6000),
      codexBase = AgentGeneration.CodexBase.Lean,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

  test("the generator's settings are master's defaults, the agent MCP under the public URL"):
    assertEquals(GenerationConfig.settings(defaults), Right(expected(AgentGeneration.Url(""))))
    assertEquals(
      GenerationConfig.settings(defaults).map(_.agentMcp),
      Right(expected(AgentGeneration.Url("http://localhost:8000/mcp/agent")).agentMcp)
    )

  test("an explicit agent MCP URL, a built-in Codex base and the reporting mod are read as written"):
    val changed = ConfigFactory
      .parseString(
        """histmersion.agents.providers.claude-code.mcp-url = "http://127.0.0.1:9/mcp/agent"
          |histmersion.agents.providers.codex.base-instructions = builtin
          |histmersion.agents.runtimes.interactive-mod = true""".stripMargin
      )
      .withFallback(defaults)
      .resolve()
    val read = GenerationConfig.settings(changed)
    assertEquals(read.map(_.agentMcp), Right(AgentGeneration.Url("http://127.0.0.1:9/mcp/agent")))
    assertEquals(read.map(_.codexBase), Right(AgentGeneration.CodexBase.Full))
    assertEquals(read.map(_.interactiveMod), Right(AgentGeneration.Mod.On))
