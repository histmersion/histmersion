package com.histmersion
package config.automation

import domain.automation.agents.AgentRole
import domain.automation.models.{Allowance, Chain, ModelSettings, Price}

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ModelSettingsConfigSuite extends FunSuite:
  private def read(
      extractor: String,
      fallthrough: String,
      allowances: String
  ): Either[ConfigDecodingError, ModelSettings.Defaults] =
    ModelSettingsConfig.settings(
      ConfigFactory.parseString(
        s"""histmersion.agents {
           |  roles { probe = "", extractor = "$extractor", reviewer = "", cold-reader = "local:qwen", skeptic = "",
           |          fixer = "", planner = "", writer = "" }
           |  prices = "qwen=0/0; claude-sonnet-4-5=3/15"
           |  allowances = "$allowances"
           |  quota { fallthrough = "$fallthrough", stale-minutes = 10 }
           |  max-concurrent-runs = 4
           |}""".stripMargin
      )
    )

  test("each role's chain, the fallthrough roles, the allowances and the prices read from the agents block"):
    val defaults = read(
      extractor = "claude-code:sonnet > local:qwen",
      fallthrough = "Reviewer, cold-reader, nobody",
      allowances = "claude-code:* = 2M tokens/5h, reserve 20%"
    ).fold(problem => fail(problem.getMessage), identity)
    assertEquals(
      defaults.chains.get(AgentRole.Extractor).flatMap(_.toOption),
      Chain.Spec.chain(Chain.Spec("claude-code:sonnet > local:qwen")).toOption
    )
    assertEquals(
      defaults.chains.get(AgentRole.ColdReader).flatMap(_.toOption),
      Chain.Spec.chain(Chain.Spec("local:qwen")).toOption
    )
    assertEquals(defaults.chains.get(AgentRole.Writer).flatMap(_.toOption), Some(Chain.empty))
    assertEquals(defaults.fallthrough, Set(AgentRole.Reviewer, AgentRole.ColdReader))
    assertEquals(
      defaults.allowances.toOption,
      Allowance.Spec.allowances(Allowance.Spec("claude-code:* = 2M tokens/5h, reserve 20%")).toOption
    )
    assertEquals(
      defaults.prices.toOption.map(_.keySet),
      Price.Spec.prices(Price.Spec("qwen=0/0; claude-sonnet-4-5=3/15")).toOption.map(_.keySet)
    )

  test("a chain or an allowance that does not read is kept as its role's problem, never as no cap"):
    val defaults = read(extractor = "nothing", fallthrough = "", allowances = "local:x = 3 bananas/day")
      .fold(problem => fail(problem.getMessage), identity)
    assert(defaults.chains.get(AgentRole.Extractor).exists(_.isLeft))
    assert(defaults.allowances.isLeft)
    assertEquals(defaults.fallthrough, Set.empty[AgentRole])
