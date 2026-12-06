package com.histmersion.config.catalogue

import com.histmersion.domain.catalogue.periods.HistoricalPeriod
import com.histmersion.domain.kernel.time.Year
import com.histmersion.util.http.Url
import com.histmersion.util.storage.Key
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PeriodsConfigSuite extends FunSuite:
  private def read(periods: String): Either[ConfigDecodingError, PeriodsConfig] =
    PeriodsConfig.settings(ConfigFactory.parseString(s"histmersion { periods { $periods } }"))

  private val all =
    """periodo-url = "https://n2t.net/ark:/99152/p0d.json",
      |periodo-collections = "p0ds9qj, p0m64td,p0qk76z",
      |seed-file = "periods/periodo-seed.json",
      |min-year = -3000000,
      |max-year = 2100""".stripMargin

  test("histmersion.periods.* reads as the typed settings"):
    assertEquals(
      read(all).map(config =>
        (config.periodoUrl, config.periodoCollections, config.seedFile, config.minYear, config.maxYear)
      ),
      Right(
        (
          Url("https://n2t.net/ark:/99152/p0d.json"),
          Vector(HistoricalPeriod.Id("p0ds9qj"), HistoricalPeriod.Id("p0m64td"), HistoricalPeriod.Id("p0qk76z")),
          Key("periods/periodo-seed.json"),
          Year(-3000000L),
          Year(2100L)
        )
      )
    )

  test("an empty collections list reads as no collections"):
    assertEquals(
      read(
        """periodo-url = "https://n2t.net/ark:/99152/p0d.json", periodo-collections = "", seed-file = "periods/periodo-seed.json", min-year = -3000000, max-year = 2100"""
      ).map(_.periodoCollections),
      Right(Vector.empty)
    )

  test("a seed file outside the data directory is refused under its key"):
    val refused = read(
      """periodo-url = "https://n2t.net/ark:/99152/p0d.json", periodo-collections = "", seed-file = "/etc/passwd", min-year = -3000000, max-year = 2100"""
    )
    refused match
      case Left(error) => assert(error.getMessage.contains("histmersion.periods.seed-file"), error.getMessage)
      case Right(read) => fail(read.toString)

  test("a seed file escaping the data directory is refused under its key"):
    val refused = read(
      """periodo-url = "https://n2t.net/ark:/99152/p0d.json", periodo-collections = "", seed-file = "../outside.json", min-year = -3000000, max-year = 2100"""
    )
    refused match
      case Left(error) => assert(error.getMessage.contains("histmersion.periods.seed-file"), error.getMessage)
      case Right(read) => fail(read.toString)
