package com.histmersion
package config.automation

import domain.automation.agents.RunRead
import domain.kernel.paging.Paging

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class RunReadConfigSuite extends FunSuite:
  test("run pages use the shared search bounds and the configured facet bound"):
    val settings = RunReadConfig
      .settings(
        ConfigFactory.parseString(
          "histmersion { limits { search = 2, max-page = 3 }, agents.run-facet-values = 4 }"
        )
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(settings, RunRead.Settings(page = Paging.Size(2), most = Paging.Size(3), facets = Paging.Size(4)))
    assertEquals(settings.size(Some(Paging.Asked(999))), Paging.Size(3))
    assertEquals(settings.size(Some(Paging.Asked(-1))), Paging.Size(2))

  test("nonpositive and unsupported page or facet bounds are refused at configuration decoding"):
    Vector("limits.search", "limits.max-page", "agents.run-facet-values").foreach { field =>
      Vector("0", "-1", "1001").foreach { invalid =>
        val configured = ConfigFactory
          .parseString(s"histmersion.$field = $invalid")
          .withFallback(
            ConfigFactory.parseString(
              "histmersion { limits { search = 2, max-page = 3 }, agents.run-facet-values = 4 }"
            )
          )
          .resolve()
        assert(RunReadConfig.settings(configured).isLeft, s"$field accepted $invalid")
      }
    }
