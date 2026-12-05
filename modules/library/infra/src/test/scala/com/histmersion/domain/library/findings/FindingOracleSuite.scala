package com.histmersion.domain.library.findings

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.domain.library.sources.{PostgresSourceRepository, Samples, SourceService}
import com.histmersion.util.database.{Instance, TestDatabase}
import munit.FunSuite

final class FindingOracleSuite extends FunSuite:
  private def period(start: Year, end: Year): Option[Period] =
    Period.from(start = start, end = end).toOption

  test("alpha's findings on the resolved fixture are master's answer, in its order"):
    TestDatabase.scratch("oraclefindings") { settings =>
      TestDatabase.opened(settings, Instance.Holder("finding-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted("oraclefindings", LibraryOracle.resource("fixture-resolved.sql"))
        val sources =
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
        val findings =
          FindingService(transactor = database.transactor, repository = PostgresFindingRepository(), sources = sources)
        val unattributed = Creator.Unattributed(Creator.Surface.Rest)
        assertEquals(
          findings
            .ofSource(Citekey("zqalpha1990_tell"))
            .map(
              _.map(found =>
                (
                  found.id,
                  found.claim,
                  found.confidence,
                  found.point,
                  found.period,
                  found.periodName,
                  found.region,
                  found.significance,
                  found.tags,
                  found.creator
                )
              )
            ),
          Right(
            Vector(
              (
                Finding.Id("zqalpha1990_tell#0"),
                Finding.Claim("the walls of Zqtell were raised around 1500 BC"),
                Some(Finding.Confidence.High),
                Some(LatLon(Latitude(40.0), Longitude(34.6))),
                period(start = Year(-1520L), end = Year(-1480L)),
                Some(Finding.PeriodName("Zq period")),
                Some(Finding.Region("Zqtell")),
                None,
                Vector(Finding.Tag("zq-claim")),
                unattributed
              ),
              (
                Finding.Id("zqalpha1990_tell#1"),
                Finding.Claim("Zqcove sent tin to Zqtell"),
                Some(Finding.Confidence.High),
                Some(LatLon(Latitude(39.2), Longitude(35.5))),
                period(start = Year(-1400L), end = Year(-1300L)),
                Some(Finding.PeriodName("Zq period")),
                Some(Finding.Region("Zqcove")),
                None,
                Vector(Finding.Tag("zq-trade")),
                unattributed
              ),
              (
                Finding.Id("zqalpha1990_tell#2"),
                Finding.Claim("the sea peoples reached Zqtell"),
                Some(Finding.Confidence.Contested),
                Some(LatLon(Latitude(40.01), Longitude(34.61))),
                period(start = Year(-1200L), end = Year(-1180L)),
                Some(Finding.PeriodName("Zq period")),
                Some(Finding.Region("Zqtell")),
                None,
                Vector(Finding.Tag("zq-claim")),
                unattributed
              )
            )
          )
        )
      }
    }
