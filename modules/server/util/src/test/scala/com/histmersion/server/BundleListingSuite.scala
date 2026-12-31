package com.histmersion
package server

import munit.FunSuite

final class BundleListingSuite extends FunSuite:
  private val requests: Vector[DataReplay.Request] = DataReplay.requests("DataOracleSuite")
  private val answer = DataOracle.resource("data/bundle.txt")
  private val since = "# work, since the shared history\n"

  private def captured(index: Int): Vector[Byte] = DataReplay.expected(requests(index)).body

  test("the listing renders master's captured whole bundle as its frozen section"):
    val whole = captured(2)
    assertNoDiff(
      "# work, whole\n" + BundleListing.listed(whole, BundleListing.names(whole, "work")),
      answer.take(answer.indexOf(since))
    )

  test("the listing renders master's captured since bundle as its frozen section"):
    val part = captured(3)
    assertNoDiff(
      since + BundleListing.listed(part, BundleListing.names(captured(2), "work")),
      answer.drop(answer.indexOf(since))
    )

  test("a listing names a bundle's records and its instance, and leaves unnamed ids alone"):
    val whole = captured(2)
    val names = BundleListing.names(whole, "work")
    assert(names.values.toSet.contains("instance:work"), names.toString)
    assert(names.values.toSet.contains("source:zzalpha2001_storm"), names.toString)
    assert(names.values.toSet.contains("tombstone:goal"), names.toString)
    assertEquals(BundleListing.entries(whole).count(_.path.startsWith("blobs/")), 7)
