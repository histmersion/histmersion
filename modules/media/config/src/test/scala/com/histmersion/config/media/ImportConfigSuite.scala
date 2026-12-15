package com.histmersion
package config.media

import domain.media.assets.Bytes
import domain.media.imports.{ImportTarget, MediaJobs, MediaRequests}
import util.http.Client

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ImportConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf")

  test("import request budgets, batch and report settings retain master's defaults"):
    val read = ImportConfig.settings(defaults.resolve()).toOption.get
    assertEquals(
      read.requests,
      MediaRequests(
        MediaRequests.Interval(500L),
        Client.Seconds(30L),
        MediaRequests.Attempt(5),
        MediaRequests.Seconds(60L),
        MediaRequests.Redirects(32)
      )
    )
    assertEquals(read.defaultLimit, ImportTarget.Limit(50))
    assertEquals(read.maxLimit, ImportTarget.Limit(500))
    assertEquals(read.importBatch, MediaJobs.Batch(50))
    assertEquals(read.samples, ImportConfig.Samples(20))
    assertEquals(read.maxBytes, Bytes.Limit(8000000L))

  test("environment values override written import pacing and batch values"):
    val written =
      ConfigFactory.parseString("histmersion.media { import-batch = 9, request-interval-ms = 15, samples = 2 }")
    val environment = ConfigFactory.parseString(
      "HISTMERSION_MEDIA_IMPORT_BATCH = 7\nHISTMERSION_MEDIA_REQUEST_INTERVAL_MS = 0\nHISTMERSION_MEDIA_SAMPLES = 4"
    )
    val overrides = ConfigFactory.parseString("""
      histmersion.media {
        import-batch = ${HISTMERSION_MEDIA_IMPORT_BATCH}
        request-interval-ms = ${HISTMERSION_MEDIA_REQUEST_INTERVAL_MS}
        samples = ${HISTMERSION_MEDIA_SAMPLES}
      }
    """)
    val read = ImportConfig
      .settings(overrides.withFallback(written).withFallback(defaults).withFallback(environment).resolve())
      .toOption
      .get
    assertEquals(read.importBatch, MediaJobs.Batch(7))
    assertEquals(read.requestIntervalMs, MediaRequests.Interval(0L))
    assertEquals(read.samples, ImportConfig.Samples(4))

  test("mistyped import values fail with the offending config path"):
    Vector(
      "request-interval-ms",
      "timeout-seconds",
      "max-retries",
      "max-retry-after-seconds",
      "max-redirects",
      "default-limit",
      "max-limit",
      "import-batch",
      "samples",
      "max-bytes"
    ).foreach { key =>
      val read = ImportConfig.settings(
        ConfigFactory.parseString(s"histmersion.media.$key = broken").withFallback(defaults).resolve()
      )
      assert(read.isLeft)
      assert(read.left.toOption.exists(_.toString.contains(key)))
    }
