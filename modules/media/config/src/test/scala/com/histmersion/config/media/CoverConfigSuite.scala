package com.histmersion
package config.media

import domain.media.assets.{Bytes, Iiif}
import util.http.Client

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class CoverConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf").resolve()

  test("cover uploads use master's byte, pixel and converter timeout budgets"):
    val settings = CoverConfig.settings(defaults).toOption.get
    assertEquals(settings.maxBytes, Bytes.Limit(8000000L))
    assertEquals(settings.thumbPx, Iiif.Dimension(330))
    assertEquals(settings.thumbnailTimeoutSeconds, Client.Seconds(60L))

  test("invalid thumbnail dimensions and timeouts refuse their config paths"):
    Vector("thumb-px", "thumbnail-timeout-seconds").foreach { key =>
      val config = ConfigFactory.parseString(s"histmersion.media.$key = 0").withFallback(defaults)
      val result = CoverConfig.settings(config)
      assert(result.isLeft)
      assert(result.left.toOption.exists(_.toString.contains(key)))
    }
