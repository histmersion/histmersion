package com.histmersion
package config.basemap

import util.http.{Client, Url}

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
      |fetch-hosts = "build.protomaps.com, download.mapterhorn.com", max-request-mb = 64, min-free-gb = 5, request-gap-ms = 250, overfetch = 0.05, timeout-seconds = 900, retries = 4,
      |sampling { max-pixels = 1048576, decoded-cache-entries = 8, rendered-cache-entries = 96, ancestor-levels = 6 },
      |vector { $layer, builds-url = "https://example.test/builds.json", build = "latest" },
      |terrain { $layer },
      |labels { $layer, files = [synthetic], max-features = 100000, max-tiles = 262144, max-generated-mb = 64, estimated-bytes = 1400000, language = "el" },
      |bathymetry { $layer, source = etopo1, request-gap-ms = 100, max-tiles = 262144, estimated-tile-bytes = 81920,
      |gebco { $layer, tile-degrees = 90, header-bytes = 262144, max-rows = 65536, max-grids = 8, row-cache-mb = 64 } }""".stripMargin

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

  test("the labels' language is read, the names the page shows unless a style says otherwise"):
    assertEquals(read(all).map(_.labels.language), Right(BasemapConfig.LabelLayer.Language("el")))

  test("an empty fetch-hosts list reads as no hosts"):
    assertEquals(
      read(all.replace("build.protomaps.com, download.mapterhorn.com", "")).map(_.fetchHosts),
      Right(Vector.empty)
    )

  test("the configured request timeout remains positive and independent of the shared HTTP default"):
    assertEquals(read(all).map(_.timeoutSeconds), Right(Client.Seconds(900L)))
    assertEquals(
      read(all.replace("timeout-seconds = 900", "timeout-seconds = 7")).map(_.timeoutSeconds),
      Right(Client.Seconds(7L))
    )
    assert(read(all.replace("timeout-seconds = 900", "timeout-seconds = 0")).isLeft)
    assert(read(all.replace("timeout-seconds = 900", "timeout-seconds = -1")).isLeft)

  test("terrain sampling budgets remain typed configuration values"):
    assertEquals(
      read(all).map(_.sampling),
      Right(
        BasemapConfig.Sampling(
          maxPixels = BasemapConfig.Sampling.MaxPixels(1048576),
          decodedCacheEntries = BasemapConfig.Sampling.DecodedCacheEntries(8),
          renderedCacheEntries = BasemapConfig.Sampling.RenderedCacheEntries(96),
          ancestorLevels = BasemapConfig.Sampling.AncestorLevels(6)
        )
      )
    )

  test("retry counts and extraction pacing remain independently configured"):
    assertEquals(read(all).map(_.retries), Right(BasemapConfig.Retries(4)))
    assertEquals(read(all.replace("retries = 4", "retries = 0")).map(_.retries), Right(BasemapConfig.Retries(0)))
    assertEquals(read(all).map(_.requestGapMs), Right(BasemapConfig.RequestGapMs(250L)))

  test("the extraction overfetch fraction is read independently of request size"):
    assertEquals(read(all).map(_.overfetch), Right(BasemapConfig.Overfetch(0.05)))
    assertEquals(
      read(all.replace("overfetch = 0.05", "overfetch = 0.0")).map(_.overfetch),
      Right(BasemapConfig.Overfetch(0.0))
    )
    assertEquals(
      read(all.replace("overfetch = 0.05", "overfetch = 0.5")).map(_.overfetch),
      Right(BasemapConfig.Overfetch(0.5))
    )

  test("a missing layer is refused under the basemap block"):
    val refused = read(
      s"""dir = "", bbox = "world", tile-cache-seconds = 86400, map-max-zoom = 16, fetch-hosts = "", max-request-mb = 64, min-free-gb = 5, request-gap-ms = 250, overfetch = 0.05, timeout-seconds = 900, retries = 4,
        |vector { $layer, builds-url = "https://example.test/builds.json", build = "latest" }""".stripMargin
    )
    refused match
      case Left(error) =>
        assert(
          error.getMessage.contains("histmersion.basemap") && error.getMessage.contains("'terrain'"),
          error.getMessage
        )
      case Right(read) => fail(read.toString)

  test("sea-floor sources are a closed configured choice and retain their acquisition budgets"):
    assertEquals(read(all).map(_.bathymetry.source), Right(BasemapConfig.BathymetryLayer.Source.Etopo1))
    assertEquals(
      read(all.replace("source = etopo1", "source = gebco")).map(_.bathymetry.source),
      Right(BasemapConfig.BathymetryLayer.Source.Gebco)
    )
    assert(read(all.replace("source = etopo1", "source = unknown")).isLeft)
    assertEquals(
      read(all).map(_.bathymetry.estimatedTileBytes),
      Right(BasemapConfig.BathymetryLayer.EstimatedTileBytes(81920L))
    )
    assertEquals(read(all).map(_.bathymetry.gebco.maxRows), Right(BasemapConfig.GebcoLayer.MaxRows(65536)))
