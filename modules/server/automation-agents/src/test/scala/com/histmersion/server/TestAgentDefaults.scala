package com.histmersion
package server

import domain.automation.agents.{Scratch, ToolResultCap}
import domain.automation.agents.generation.AgentGeneration

trait TestAgentDefaults extends TestDefaults:
  def scratchLimits: Scratch.Limits = Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(1048576))

  def toolResultCaps: ToolResultCap =
    ToolResultCap(ToolResultCap.Chars(8000), ToolResultCap.Chars(4000), ToolResultCap.Rows(50))

  def agentGeneration: AgentGeneration =
    AgentGeneration.served(
      AgentGeneration
        .Served(publicUrl = AgentGeneration.Url("http://localhost:8000"), agentMcp = AgentGeneration.Url("")),
      claudeMod = AgentGeneration.Mod.On,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = AgentGeneration.Tokens(6000),
      codexBase = AgentGeneration.CodexBase.Lean,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

object TestAgentDefaults extends TestAgentDefaults
