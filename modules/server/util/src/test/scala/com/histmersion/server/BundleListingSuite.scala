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

  test("every entry of master's captured bundles carries its declared size whole, padded to a 512-byte block"):
    Vector(captured(2), captured(3)).foreach { bundle =>
      val entries = BundleListing.entries(bundle)
      assert(entries.nonEmpty)
      entries.foreach(entry => assert(entry.framed, s"${entry.path}: ${entry.declared.toString} declared"))
    }

  test("an entry is framed only when its size is in range, read whole and padded to the block"):
    val data = ByteFixture.of("zq")
    assert(BundleListing.Entry("a", data, declared = 2L, padding = 510).framed)
    assert(BundleListing.Entry("a", Vector.empty, declared = 0L, padding = 0).framed)
    assert(!BundleListing.Entry("a", data, declared = 3L, padding = 509).framed)
    assert(!BundleListing.Entry("a", data, declared = 2L, padding = 100).framed)
    assert(!BundleListing.Entry("a", data, declared = -2L, padding = 2).framed)
    assert(!BundleListing.Entry("a", Vector.empty, declared = BundleListing.largest + 512L, padding = 0).framed)
    assertEquals(BundleListing.padded(512L), 0L)
    assertEquals(BundleListing.padded(513L), 511L)

  test("a listing names a bundle's records and its instance, and leaves unnamed ids alone"):
    val whole = captured(2)
    val names = BundleListing.names(whole, "work")
    assert(names.values.toSet.contains("instance:work"), names.toString)
    assert(names.values.toSet.contains("source:zzalpha2001_storm"), names.toString)
    assert(names.values.toSet.contains("tombstone:goal"), names.toString)
    assertEquals(BundleListing.entries(whole).count(_.path.startsWith("blobs/")), 7)
