package com.histmersion
package config.library

import domain.automation.models.{ModelStep, ToolLoop}
import domain.catalogue.gazetteer.Geocode
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class EnrichmentConfigSuite extends FunSuite:
  private val reference = """
    histmersion.agents {
      enrich {
        window-chars = 9000
        max-windows = 3
        head-chars = 4000
        upstream = false
        guards {
          min-placed-share = 0.5
          century-gap-years = 500
          pointer-phrases = "this date, , as listed, this date"
        }
      }
      verify { quote-min-ratio = 0.9, max-abs-year = 3000000 }
    }
  """
  private val steps = ModelStep.Limits(
    ToolLoop.Iteration(4),
    ToolLoop.MaxTokens(3000),
    ModelStep.Retries(2),
    ModelStep.Chars(10000),
    retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
  )
  private val limit = Duration.ofSeconds(60)

  test("the existing gazetteer placeholder setting is read as catalogue policy"):
    assertEquals(
      EnrichmentConfig.placeholder(ConfigFactory.parseString("histmersion.places.geocode-placeholder-min = 4")),
      Right(Geocode.PlaceholderMin(4))
    )
    assert(
      EnrichmentConfig
        .placeholder(ConfigFactory.parseString("histmersion.places.geocode-placeholder-min = wrong"))
        .isLeft
    )

  test("the existing enrich and verify keys build the complete workflow policy"):
    val read = EnrichmentConfig
      .settings(ConfigFactory.parseString(reference), steps, limit)
      .fold(error => fail(error.toString), identity)
    assertEquals(read.windowChars, Enrichment.Window.Chars(9000))
    assertEquals(read.maxWindows, Enrichment.Window.Count(3))
    assertEquals(read.minimum, Enrichment.Minimum(0.9))
    assertEquals(read.maximum, EnrichmentCheck.MaximumYear(3000000L))
    assertEquals(
      read.guards.pointerPhrases,
      Vector(EnrichmentCheck.Text("this date"), EnrichmentCheck.Text("as listed"))
    )
    assertEquals(read.upstream, EnrichSource.Network.Disabled)
    assertEquals(read.steps, steps)
    assertEquals(read.limit, limit)

  test("invalid quote ratios and negative guard gaps are refused before the workflow is built"):
    assert(
      EnrichmentConfig
        .settings(
          ConfigFactory.parseString(reference.replace("quote-min-ratio = 0.9", "quote-min-ratio = 1.1")),
          steps,
          limit
        )
        .isLeft
    )
    assert(
      EnrichmentConfig
        .settings(
          ConfigFactory.parseString(reference.replace("century-gap-years = 500", "century-gap-years = -1")),
          steps,
          limit
        )
        .isLeft
    )
