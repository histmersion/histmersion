package com.histmersion
package config.library

import domain.library.workflows.AutoEnrich

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AutoEnrichConfigSuite extends FunSuite:
  test("auto enrichment reads the two existing agent switches independently"):
    val both = ConfigFactory.parseString("histmersion.agents { enabled = true, auto-enrich = true }")
    assertEquals(
      AutoEnrichConfig.settings(both),
      Right(AutoEnrich.Settings(agents = AutoEnrich.Switch.On, autoEnrich = AutoEnrich.Switch.On))
    )
    val off = ConfigFactory.parseString("histmersion.agents { enabled = false, auto-enrich = true }")
    assertEquals(
      AutoEnrichConfig.settings(off),
      Right(AutoEnrich.Settings(agents = AutoEnrich.Switch.Off, autoEnrich = AutoEnrich.Switch.On))
    )
    val disabled = ConfigFactory.parseString("histmersion.agents { enabled = true, auto-enrich = false }")
    assertEquals(
      AutoEnrichConfig.settings(disabled),
      Right(AutoEnrich.Settings(agents = AutoEnrich.Switch.On, autoEnrich = AutoEnrich.Switch.Off))
    )

  test("a missing or malformed switch is refused before a dispatcher is built"):
    assert(AutoEnrichConfig.settings(ConfigFactory.parseString("histmersion.agents.enabled = true")).isLeft)
    assert(
      AutoEnrichConfig
        .settings(ConfigFactory.parseString("histmersion.agents { enabled = true, auto-enrich = wrong }"))
        .isLeft
    )
