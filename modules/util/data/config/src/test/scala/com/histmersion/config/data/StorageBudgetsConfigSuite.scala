package com.histmersion
package config.data

import util.data.diagnostics.DiagnosticsService
import util.data.storage.{StorageBudgets, StorageCache}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class StorageBudgetsConfigSuite extends FunSuite:
  test("the storage block's time to live, patience, top tables and low-free floor become the budgets"):
    val config = ConfigFactory.parseString(
      "histmersion.storage { ttl-seconds = 60, wait-millis = 1500, max-millis = 5000, max-entries = 500000, " +
        "top-tables = 5, low-free-gb = 10 }"
    )
    assertEquals(
      StorageBudgetsConfig.read(config),
      Right(
        StorageBudgets(
          cache = StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ofMillis(1500)),
          tables = DiagnosticsService.Limit(5),
          lowFree = StorageBudgets.LowFree(10000000000L)
        )
      )
    )

  test("negative budgets are floored at zero and a missing key is refused"):
    val floored = ConfigFactory.parseString(
      "histmersion.storage { ttl-seconds = -1, wait-millis = -1, top-tables = 0, low-free-gb = -3 }"
    )
    assertEquals(
      StorageBudgetsConfig.read(floored),
      Right(
        StorageBudgets(
          cache = StorageCache.Settings(ttl = Duration.ZERO, waiting = Duration.ZERO),
          tables = DiagnosticsService.Limit(0),
          lowFree = StorageBudgets.LowFree(0L)
        )
      )
    )
    assert(StorageBudgetsConfig.read(ConfigFactory.parseString("histmersion.storage { ttl-seconds = 60 }")).isLeft)
