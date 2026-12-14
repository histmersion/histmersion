package com.histmersion
package config.media

import domain.media.assets.Bytes
import domain.media.covers.OpenLibrary
import domain.media.imports.MediaRequests
import util.http.Client

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class OpenLibraryConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf").resolve()

  test("Open Library retains master's endpoints, sizes, pacing, timeout and retry budgets"):
    val config = OpenLibraryConfig.settings(defaults).toOption.get
    assertEquals(config.maxBytes, Bytes.Limit(8000000L))
    assertEquals(
      config.remote,
      OpenLibrary.Settings(
        images = OpenLibrary.BaseUrl("https://covers.openlibrary.org"),
        pages = OpenLibrary.BaseUrl("https://openlibrary.org"),
        size = OpenLibrary.Size("L"),
        thumbSize = OpenLibrary.Size("M")
      )
    )
    assertEquals(
      config.requests,
      MediaRequests(
        MediaRequests.Interval(3000L),
        Client.Seconds(30L),
        MediaRequests.Attempt(5),
        MediaRequests.Seconds(60L),
        MediaRequests.Redirects(32)
      )
    )

  test("Open Library config reports malformed scalar paths instead of retaining a partial policy"):
    Vector("timeout-seconds", "max-retries", "max-retry-after-seconds", "max-redirects", "covers.request-interval-ms")
      .foreach { key =>
        val result = OpenLibraryConfig.settings(
          ConfigFactory.parseString(s"histmersion.media.$key = broken").withFallback(defaults)
        )
        assert(result.isLeft)
        assert(result.left.toOption.exists(_.toString.contains(key.split('.').last)))
      }
