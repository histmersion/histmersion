package com.histmersion
package config.library

import domain.library.acquisition.Scholarly
import domain.library.workflows.CurrencyCheck

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class CurrencyConfigSuite extends FunSuite:
  test("currency reads scheduler limits without retaining unrelated scheduler settings"):
    val root = ConfigFactory.parseString("""histmersion.agents.scheduler {
      currency-sources = 30
      followups-per-source = 20
      enabled = false
    }""")
    assertEquals(
      CurrencyConfig.settings(root),
      Right(CurrencyCheck.Settings(CurrencyCheck.Limit(30), Scholarly.Limit(20)))
    )

  test("invalid or missing followup limits are refused"):
    assert(
      CurrencyConfig
        .settings(ConfigFactory.parseString("""histmersion.agents.scheduler {
      currency-sources = 30
      followups-per-source = 0
    }"""))
        .isLeft
    )
    assert(
      CurrencyConfig.settings(ConfigFactory.parseString("histmersion.agents.scheduler.currency-sources = 30")).isLeft
    )
