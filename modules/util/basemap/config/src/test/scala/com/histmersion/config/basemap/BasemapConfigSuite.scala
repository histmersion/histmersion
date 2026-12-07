package com.histmersion.config.basemap

import com.histmersion.util.http.Url
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class BasemapConfigSuite extends FunSuite:
  private def read(basemap: String): Either[ConfigDecodingError, BasemapConfig] =
    BasemapConfig.settings(ConfigFactory.parseString(s"histmersion { basemap { $basemap } }"))

  private val layer =
    """url = "https://example.test/l.pmtiles", max-zoom = 12, attribution = "test", extra-key = "ignored""""

  private val all =
    s"""dir = "", bbox = "world", tile-cache-seconds = 86400, map-max-zoom = 16,
      |fetch-hosts = "build.protomaps.com, download.mapterhorn.com", max-request-mb = 64,
      |vector { $layer, builds-url = "https://example.test/builds.json", build = "latest" },
      |terrain { $layer },
      |labels { $layer },
      |bathymetry { $layer }""".stripMargin

  test("histmersion.basemap.* reads as the typed settings, ignoring the master-only keys"):
    assertEquals(
      read(all).map(config =>
        (
          config.dir,
          config.bbox,
          config.tileCacheSeconds,
          config.mapMaxZoom,
          config.fetchHosts,
          config.vector.url,
          config.vector.maxZoom,
          config.vector.attribution,
          config.terrain.url,
          config.labels.url,
          config.bathymetry.url
        )
      ),
      Right(
        (
          BasemapConfig.Dir(""),
          BasemapConfig.Bbox("world"),
          BasemapConfig.TileCacheSeconds(86400),
          BasemapConfig.MapMaxZoom(16),
          Vector(BasemapConfig.FetchHost("build.protomaps.com"), BasemapConfig.FetchHost("download.mapterhorn.com")),
          Url("https://example.test/l.pmtiles"),
          BasemapConfig.Layer.MaxZoom(12),
          BasemapConfig.Layer.Attribution("test"),
          Url("https://example.test/l.pmtiles"),
          Url("https://example.test/l.pmtiles"),
          Url("https://example.test/l.pmtiles")
        )
      )
    )

  test("an empty fetch-hosts list reads as no hosts"):
    assertEquals(
      read(all.replace("build.protomaps.com, download.mapterhorn.com", "")).map(_.fetchHosts),
      Right(Vector.empty)
    )

  test("a missing layer is refused under the basemap block"):
    val refused = read(
      s"""dir = "", bbox = "world", tile-cache-seconds = 86400, map-max-zoom = 16, fetch-hosts = "", max-request-mb = 64,
        |vector { $layer, builds-url = "https://example.test/builds.json", build = "latest" }""".stripMargin
    )
    refused match
      case Left(error) =>
        assert(
          error.getMessage.contains("histmersion.basemap") && error.getMessage.contains("'terrain'"),
          error.getMessage
        )
      case Right(read) => fail(read.toString)
