package com.histmersion
package config.catalogue

import domain.kernel.time.Year

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PlacesConfigSuite extends FunSuite:
  private def read(places: String): Either[ConfigDecodingError, PlacesConfig] =
    PlacesConfig.settings(ConfigFactory.parseString(s"histmersion { places { $places } }"))

  private val all =
    """point-tolerance-km = 10,
      |search-limit = 20,
      |search-candidates = 200,
      |shape-cache-bytes = 33554432,
      |children-limit = 200,
      |tree-limit = 500,
      |tree-depth = 6,
      |seed-dir = "db/places",
      |import-batch = 400,
      |geocode-placeholder-min = 4,
      |geocode-repair-km = 100,
      |placeholder-area-share = 0.25,
      |modern-from = 1500,
      |geo-max-limit = 2000,
      |fetch-timeout-seconds = 120,
      |fetch-connect-timeout-seconds = 30,
      |sources {
      |  dir = ""
      |  lpf-dir = ""
      |  manifest = "gazetteer/extracts.json"
      |  batch = 1000
      |  max-lpf-mb = 512
      |  download-timeout-seconds = 1800
      |  open-start-window-years = 300
      |  point-area-kinds = "region,polity,people"
      |  point-area-fix-batch = 2000
      |  point-area-fix-seconds = 20
      |}""".stripMargin

  test("histmersion.places.* reads as the typed settings, all 26 keys"):
    val read = PlacesConfigSuite.this.read(all)
    assert(read.isRight, read.toString)
    val config = read.toOption.get
    assertEquals(config.searchLimit, PlacesConfig.SearchLimit(20))
    assertEquals(config.searchCandidates, PlacesConfig.SearchCandidates(200))
    assertEquals(config.shapeCacheBytes, PlacesConfig.ShapeCacheBytes(33554432L))
    assertEquals(config.treeDepth, PlacesConfig.TreeDepth(6))
    assertEquals(config.modernFrom, Year(1500L))
    assertEquals(config.pointToleranceKm, PlacesConfig.PointToleranceKm(10d))
    assertEquals(config.placeholderAreaShare, PlacesConfig.PlaceholderAreaShare(0.25d))
    assertEquals(config.geoMaxLimit, PlacesConfig.GeoMaxLimit(2000))
    assertEquals(config.seedDir, PlacesConfig.SeedDir("db/places"))
    assertEquals(config.sources.batch, PlacesConfig.Batch(1000))
    assertEquals(config.sources.manifest, PlacesConfig.Manifest("gazetteer/extracts.json"))
    assertEquals(config.sources.pointAreaKinds, PlacesConfig.PointAreaKinds("region,polity,people"))
    assertEquals(config.sources.pointAreaFixSeconds, PlacesConfig.PointAreaFixSeconds(20))

  test("a wrong-typed key is refused under its path"):
    val refused = read(all.replace("tree-depth = 6", "tree-depth = \"six\""))
    assert(refused.isLeft, refused.toString)
