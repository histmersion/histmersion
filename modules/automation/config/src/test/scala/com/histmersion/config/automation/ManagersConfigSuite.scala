package com.histmersion
package config.automation

import domain.automation.managers.Manager

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

import java.time.Duration

final class ManagersConfigSuite extends FunSuite:
  private def configured(changed: String): Config =
    ConfigFactory
      .parseString(changed)
      .withFallback(ConfigFactory.parseString("""
        histmersion.agents {
          enabled = false
          max-concurrent-runs = 4
          managers {
            enabled = true
            tick-seconds = 30
            keep-events-days = 90
            backoff-minutes = 15
            max-backoff-minutes = 360
            max-failures = 3
            daily-usd = 0
          }
          scheduler.min-interval-minutes = 60
        }
      """))
      .resolve()

  test("the bundled managers run only while agents run, and carry master's backoff, cap and pruning"):
    val bundled = ManagersConfig.settings(configured("")).fold(problem => fail(problem.toString), identity)
    assertEquals(bundled.running, ManagersConfig.Running.Off)
    assertEquals(bundled.tick, Duration.ofSeconds(30))
    assertEquals(bundled.minInterval, Duration.ofMinutes(60))
    assertEquals(
      bundled.supervisor.retries,
      Manager.Retries(
        base = Manager.Config.Minutes(15),
        cap = Manager.Config.Minutes(360),
        maxFailures = Manager.Config.Count(3)
      )
    )
    assertEquals(bundled.supervisor.keepEvents, Duration.ofDays(90))
    assertEquals(bundled.dailyCap, None)
    val capped = ManagersConfig.settings(configured("histmersion.agents.managers.daily-usd = 2.5")).map(_.dailyCap)
    assertEquals(capped, Right(Some(Manager.Config.Usd(2.5))))

  test("agents on runs the managers unless managers are off; keep-events-days 0 keeps every event"):
    val on = ManagersConfig.settings(configured("histmersion.agents.enabled = true")).map(_.running)
    assertEquals(on, Right(ManagersConfig.Running.On))
    val off = ManagersConfig.settings(
      configured("histmersion.agents { enabled = true, managers.enabled = false }")
    )
    assertEquals(off.map(_.running), Right(ManagersConfig.Running.Off))
    val kept = ManagersConfig.settings(configured("histmersion.agents.managers.keep-events-days = 0"))
    assertEquals(kept.map(_.supervisor.keepEvents), Right(Duration.ofDays(36_500L)))
    assert(ManagersConfig.settings(configured("histmersion.agents.managers.tick-seconds = 0")).isLeft)
