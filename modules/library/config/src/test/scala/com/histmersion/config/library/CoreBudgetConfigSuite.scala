package com.histmersion.config.library

import com.histmersion.domain.library.acquisition.CoreQuota
import java.time.Duration
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class CoreBudgetConfigSuite extends FunSuite:
  private def settings(extra: String) = CoreBudgetConfig.settings(
    ConfigFactory
      .parseString(extra)
      .withFallback(ConfigFactory.parseString("""histmersion.acquire.core {
      per-minute = 20
      daily-tokens = 900
      search-daily-tokens = 600
      lookup-cost = 1
      search-cost = 1
      exhausted-pause-seconds = 60
      max-wait-seconds = 30
    }"""))
      .resolve()
  )

  test("the host reads every CORE limit from settings"):
    val read = settings("histmersion.acquire.core.search-cost = 3").map(_.limits)
    assertEquals(read.map(_.perMinute), Right(CoreQuota.Count(20L)))
    assertEquals(read.map(_.dailyTokens), Right(CoreQuota.Count(900L)))
    assertEquals(read.map(_.searchDailyTokens), Right(CoreQuota.Count(600L)))
    assertEquals(read.map(_.searchCost), Right(CoreQuota.Count(3L)))
    assertEquals(read.map(_.maxWait), Right(Duration.ofSeconds(30L)))

  test("negative spending, negative waits and values the existing table cannot hold are rejected"):
    assert(settings("histmersion.acquire.core.lookup-cost = -1").isLeft)
    assert(settings("histmersion.acquire.core.max-wait-seconds = -1").isLeft)
    assert(settings("histmersion.acquire.core.daily-tokens = 2147483648").isLeft)
