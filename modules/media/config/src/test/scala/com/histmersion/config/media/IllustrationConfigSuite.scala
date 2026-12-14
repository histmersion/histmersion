package com.histmersion
package config.media

import domain.media.figures.FigurePick

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class IllustrationConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf").resolve()

  test("read all six illustration thresholds with master's defaults"):
    assertEquals(
      IllustrationConfig.settings(defaults).toOption.get,
      FigurePick.Rules(
        FigurePick.Pixels(160),
        FigurePick.Area(40000L),
        FigurePick.Ratio(4.0),
        FigurePick.References(2),
        FigurePick.Page(6),
        FigurePick.Count(5)
      )
    )

  test("read changed thresholds and retain the failing path for a malformed threshold"):
    val changed = ConfigFactory.parseString("histmersion.media.illustrations.min-side = 240").withFallback(defaults)
    assertEquals(IllustrationConfig.settings(changed).toOption.get.minSide, FigurePick.Pixels(240))
    val broken = ConfigFactory.parseString("histmersion.media.illustrations.min-area = broken").withFallback(defaults)
    assert(IllustrationConfig.settings(broken).left.toOption.exists(_.toString.contains("min-area")))
