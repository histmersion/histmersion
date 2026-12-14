package com.histmersion
package util.data.exchange

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class BundleScopeSuite extends FunSuite:
  test("incremental selection is strictly after the previous observation"):
    val clock = Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
    val time = Bundle.Time.now(clock)
    assertEquals(Bundle.Time.newer("row", time, None), Some("row"))
    assertEquals(Bundle.Time.newer("row", time, Some(time)), None)
    val earlier = Bundle.Time.now(Clock.offset(clock, Duration.ofNanos(-1)))
    assertEquals(Bundle.Time.newer("row", time, Some(earlier)), Some("row"))

  test("cursor ordering follows Unicode code points and orders prefixes first"):
    val values = Vector(Bundle.Cursor("😀"), Bundle.Cursor("a"), Bundle.Cursor("\ue000"), Bundle.Cursor("aa"))
    assertEquals(
      values.sorted(using Bundle.Cursor.codepoint),
      Vector(Bundle.Cursor("a"), Bundle.Cursor("aa"), Bundle.Cursor("\ue000"), Bundle.Cursor("😀"))
    )

  test("bundle order preserves master kind order before auxiliary entries"):
    assertEquals(Entry.bundleOrder.take(Kind.values.length), Kind.values.toVector.map(_.entry))
    assertEquals(Entry.bundleOrder.lastOption, Some(Entry.Name("entities/tombstones.ndjson")))
    assertEquals(Entry.bundleOrder.reverse.sorted(using Entry.Name.bundled), Entry.bundleOrder)
