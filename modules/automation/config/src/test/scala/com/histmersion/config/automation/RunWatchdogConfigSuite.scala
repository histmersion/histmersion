package com.histmersion
package config.automation

import domain.automation.agents.RunWatchdog

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

import java.time.Duration

final class RunWatchdogConfigSuite extends FunSuite:
  private def configured(changed: String): Config = ConfigFactory
    .parseString(changed)
    .withFallback(ConfigFactory.parseString("""
    histmersion.agents {
      watchdog {
        stall-minutes = 0
        stall-grace-minutes = 5
        resume-minutes = 10
        max-stalls = 3
        heartbeat-seconds = 30
        interrupted-resume-minutes = 1
      }
      providers {
        anthropic.timeout-seconds = 30
        openai.timeout-seconds = 45
        local.timeout-seconds = 60
        claude-code.timeout-seconds = 90
        codex.timeout-seconds = 120
        opencode.timeout-seconds = 305
      }
    }
  """))
    .resolve()

  test("the automatic stall threshold rounds the longest timeout up and adds the configured margin"):
    assertEquals(RunWatchdogConfig.providerLimit(configured("")), Right(Duration.ofSeconds(305)))
    val settings = RunWatchdogConfig.settings(configured("")).fold(problem => fail(problem.toString), identity)
    assertEquals(
      settings,
      RunWatchdog.Settings(
        stall = Duration.ofMinutes(11),
        resume = Duration.ofMinutes(10),
        maximum = RunWatchdog.Maximum(3),
        heartbeat = Duration.ofSeconds(30),
        interruptedResume = Duration.ofMinutes(1)
      )
    )
    val overridden = RunWatchdogConfig
      .settings(configured("histmersion.agents.watchdog.stall-minutes = 2"))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(overridden.stall, Duration.ofMinutes(2))
    val noMargin = RunWatchdogConfig
      .settings(configured("histmersion.agents.watchdog.stall-grace-minutes = 0"))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(noMargin.stall, Duration.ofMinutes(6))

  test("invalid heartbeat, retry delays, margin or maximum count is refused"):
    Vector(
      "heartbeat-seconds = 0",
      "resume-minutes = -1",
      "interrupted-resume-minutes = -1",
      "stall-grace-minutes = -1",
      "max-stalls = 0"
    )
      .foreach(change =>
        assert(RunWatchdogConfig.settings(configured(s"histmersion.agents.watchdog.$change")).isLeft, change)
      )
