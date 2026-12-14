package com.histmersion
package config.media

import domain.media.assets.{Bytes, Iiif}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class MediaConfigSuite extends FunSuite:
  private def defaults: MediaConfig.Block =
    MediaConfig.settings(ConfigFactory.load()).fold(error => fail(error.toString), identity)

  test("read master figure and rendition limits without the collections map"):
    val config = defaults
    assertEquals(config.limits.assetBytes, Bytes.Limit(16777216L))
    assertEquals(config.media.maxBytes, Bytes.Limit(8000000L))
    assertEquals(config.media.displayPx, MediaConfig.Pixels(1280))
    assertEquals(config.media.thumbPx, MediaConfig.Pixels(330))

  test("read strictly positive image budgets independently of collection policies"):
    assertEquals(
      defaults.media.image,
      Iiif.Budget(
        inputBytes = Iiif.ByteBudget(16777216),
        inputPixels = Iiif.PixelBudget(40000000L),
        outputPixels = Iiif.PixelBudget(16000000L),
        outputBytes = Iiif.ByteBudget(16777216)
      )
    )
    Vector("input-bytes", "input-pixels", "output-pixels", "output-bytes").foreach { key =>
      val config = ConfigFactory.parseString(s"histmersion.media.image.$key = 0").withFallback(ConfigFactory.load())
      assert(MediaConfig.settings(config).isLeft, key)
    }

  test("bound an import limit using master's default, minimum and maximum"):
    val config = defaults.media
    assertEquals(config.limit(None), MediaConfig.Limit(50))
    assertEquals(config.limit(Some(MediaConfig.Limit(0))), MediaConfig.Limit(50))
    assertEquals(config.limit(Some(MediaConfig.Limit(-2))), MediaConfig.Limit(50))
    assertEquals(config.limit(Some(MediaConfig.Limit(12))), MediaConfig.Limit(12))
    assertEquals(config.limit(Some(MediaConfig.Limit(900))), MediaConfig.Limit(500))

  test("refuse a malformed limit at its config path"):
    val config = ConfigFactory.parseString("histmersion.media.max-limit = broken").withFallback(ConfigFactory.load())
    val result = MediaConfig.settings(config)
    assert(result.isLeft, result.toString)
    assert(result.left.toOption.exists(_.toString.contains("max-limit")))
