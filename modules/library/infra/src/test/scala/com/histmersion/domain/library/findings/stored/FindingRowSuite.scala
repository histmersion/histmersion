package com.histmersion.domain.library.findings.stored

import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.library.findings.Finding
import munit.FunSuite

final class FindingRowSuite extends FunSuite:
  test("every stored confidence and significance word reads as its case, and only those"):
    assertEquals(
      Vector("high", "medium", "low", "contested").map(FindingRow.confidence),
      Finding.Confidence.values.toVector.map(Some(_))
    )
    assertEquals(
      Vector("mention", "discussion", "analysis", "primary_topic").map(FindingRow.significance),
      Finding.Significance.values.toVector.map(Some(_))
    )
    assertEquals(FindingRow.confidence("High"), None)
    assertEquals(FindingRow.significance("primary topic"), None)

  test("a point needs both coordinates, each in its range"):
    assertEquals(
      FindingRow.point(latitude = Some(FindingRow.Degrees(40.5)), longitude = Some(FindingRow.Degrees(-3.25))),
      Right(Some(LatLon(Latitude(40.5), Longitude(-3.25))))
    )
    assertEquals(FindingRow.point(latitude = None, longitude = None), Right(None))
    assertEquals(
      FindingRow.point(latitude = Some(FindingRow.Degrees(40.5)), longitude = None),
      Left(FindingRow.Malformed.BadPoint)
    )
    assertEquals(
      FindingRow.point(latitude = Some(FindingRow.Degrees(91.0)), longitude = Some(FindingRow.Degrees(0.0))),
      Left(FindingRow.Malformed.BadPoint)
    )
