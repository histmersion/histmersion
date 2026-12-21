package com.histmersion
package config.automation

import domain.automation.agents.{Engine, Lease, RunSupervisor}

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

import java.time.Duration

final class RunSupervisorConfigSuite extends FunSuite:
  private def configured(text: String): Config = ConfigFactory.parseString(text)

  test("the run width and lease timings read from their own configured bounds"):
    val settings = RunSupervisorConfig
      .settings(configured("""
      histmersion.agents {
        enabled = true
        max-concurrent-runs = 4
        lease { ttl-seconds = 30, renew-every-seconds = 5, stop-grace-seconds = 15 }
      }
    """))
      .fold(error => fail(error.getMessage), identity)
    assertEquals(settings.enabled, RunSupervisor.Enabled.On)
    assertEquals(settings.width, Engine.Width(4))
    assertEquals(settings.ttl, Lease.Ttl(30L))
    assertEquals(settings.every, Duration.ofSeconds(5))
    assertEquals(settings.grace, Lease.Keeper.Grace.of(Duration.ofSeconds(15)))

  test("zero width, nonpositive timings and renewal at or after expiry are refused"):
    val base = configured("""
      histmersion.agents {
        enabled = false
        max-concurrent-runs = 4
        lease { ttl-seconds = 30, renew-every-seconds = 5, stop-grace-seconds = 15 }
      }
    """)
    Vector(
      "max-concurrent-runs = 0",
      "lease.ttl-seconds = 0",
      "lease.renew-every-seconds = 0",
      "lease.stop-grace-seconds = -1",
      "lease.renew-every-seconds = 30",
      "lease.renew-every-seconds = 31"
    ).foreach { invalid =>
      val changed = configured("histmersion.agents { " + invalid + " }").withFallback(base)
      assert(RunSupervisorConfig.settings(changed).isLeft, invalid)
    }
