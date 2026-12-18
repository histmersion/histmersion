package com.histmersion
package api.data.storage

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class StorageReportSuite extends FunSuite:
  private def entry: StorageReport.Entry = StorageReport.Entry(
    key = StorageReport.Entry.Key("basemap"),
    label = StorageReport.Entry.Label("Terrain cache"),
    group = StorageReport.Entry.Group("caches"),
    path = Some(StorageReport.Entry.Path("cache/basemap")),
    bytes = Some(StorageReport.Entry.Bytes(2000L)),
    files = Some(StorageReport.Entry.Files(1L)),
    exists = StorageReport.Entry.Exists(literal = true),
    partial = StorageReport.Entry.Partial(literal = true),
    within = None,
    detail = Some(StorageReport.Entry.Detail("vector 2.0 kB")),
    shrink = Some(StorageReport.Entry.Advice("histmersion basemap rm")),
    volume = Some(StorageReport.Volume.Id("disk")),
    host = StorageReport.Entry.Host("server")
  )

  private def reported(
      entries: Vector[StorageReport.Entry],
      volumes: Vector[StorageReport.Volume],
      problems: Vector[StorageReport.Problem]
  ): StorageReport = StorageReport(
    measuring = StorageReport.Measuring(literal = false),
    measuredAt = None,
    tookMillis = None,
    ageSeconds = None,
    entries = entries,
    tables = Vector.empty,
    volumes = volumes,
    backups = None,
    lowFreeBytes = StorageReport.Entry.Bytes(10000000000L),
    hints = Vector.empty,
    problems = problems
  )

  test("a volume under the low-free floor names its three biggest top-level entries that can shrink"):
    val disk = StorageReport.Volume.Id("disk")
    def sized(key: StorageReport.Entry.Key, bytes: StorageReport.Entry.Bytes): StorageReport.Entry =
      StorageReport.Entry(
        key = key,
        label = StorageReport.Entry.Label("store"),
        group = StorageReport.Entry.Group("caches"),
        path = None,
        bytes = Some(bytes),
        files = None,
        exists = StorageReport.Entry.Exists(literal = true),
        partial = StorageReport.Entry.Partial(literal = false),
        within = None,
        detail = None,
        shrink = Some(StorageReport.Entry.Advice("shrink it")),
        volume = Some(disk),
        host = StorageReport.Entry.Host("server")
      )
    val entries = Vector(
      sized(StorageReport.Entry.Key("a"), StorageReport.Entry.Bytes(1000L)),
      sized(StorageReport.Entry.Key("b"), StorageReport.Entry.Bytes(5000L)),
      sized(StorageReport.Entry.Key("c"), StorageReport.Entry.Bytes(3000L)),
      sized(StorageReport.Entry.Key("d"), StorageReport.Entry.Bytes(2000L))
    )
    val low = StorageReport.Volume(disk, StorageReport.Entry.Bytes(100000L), StorageReport.Entry.Bytes(500L))
    val roomy = StorageReport.Volume(
      StorageReport.Volume.Id("roomy"),
      StorageReport.Entry.Bytes(100000L),
      StorageReport.Entry.Bytes(90000L)
    )
    val hints = StorageReport.Hint.of(entries, Vector(roomy, low), StorageReport.Entry.Bytes(1000L))
    assertEquals(
      hints.map(_.shown),
      Vector(
        "Low disk space on disk: 500 B free of 100.0 kB. Biggest here: store 5.0 kB (shrink it); " +
          "store 3.0 kB (shrink it); store 2.0 kB (shrink it)."
      )
    )

  test("the shrink advice follows master's table and the configured keep"):
    assertEquals(
      StorageReport.Entry.Advice.shrink(StorageReport.Entry.Key("backups"), StorageReport.Backups.Keep(2)).map(_.shown),
      Some("lower backups.keep (now 2) — the next backup deletes the older archives")
    )
    assertEquals(
      StorageReport.Entry.Advice.shrink(StorageReport.Entry.Key("backups"), StorageReport.Backups.Keep(0)).map(_.shown),
      Some("set backups.keep (now 0 = keep every archive), or delete old archives")
    )
    assertEquals(
      StorageReport.Entry.Advice.shrink(StorageReport.Entry.Key("originals"), StorageReport.Backups.Keep(2)),
      None
    )

  test("the storage entry retains its values, Boolean flags and absent parent on the wire"):
    val encoded = writeToString(entry)
    val decoded = readFromString[StorageReport.Entry](encoded)
    assertEquals(writeToString(decoded), encoded)
    assert(encoded.contains("\"within\":null"))
    assert(encoded.contains("\"partial\":true"))
    assert(encoded.contains("\"bytes\":2000"))

  test("byte descriptions retain the original SI units and decimal point"):
    val values = Vector(
      StorageReport.Entry.Bytes(0L),
      StorageReport.Entry.Bytes(999L),
      StorageReport.Entry.Bytes(1000L),
      StorageReport.Entry.Bytes(2000L),
      StorageReport.Entry.Bytes(1000000L)
    )
    assertEquals(values.map(_.human.shown), Vector("0 B", "999 B", "1.0 kB", "2.0 kB", "1.0 MB"))

  test("partial Markdown sizes are lower bounds and retain paths, detail, advice and read problems"):
    val report = reported(Vector(entry), Vector.empty, Vector(StorageReport.Problem("an unreadable entry")))
    val rendered = StorageReport.markdown(report).shown
    assert(rendered.contains("at least 2.0 kB"))
    assert(rendered.contains("cache/basemap"))
    assert(rendered.contains("vector 2.0 kB"))
    assert(rendered.contains("histmersion basemap rm"))
    assert(rendered.contains("problem: an unreadable entry"))

  test("the data directory's other files name eight of them and count the rest as master did"):
    import StorageReport.Entry.Path
    val names = Vector(Path("a"), Path("b"), Path("c"), Path("d"), Path("e"), Path("f"), Path("g"), Path("h"))
      ++ Vector(Path("i"), Path("j"))
    val directory = StorageReport.Entry.Path("/data")
    val complete = StorageReport.Entry.Detail.Listing.Complete
    val truncated = StorageReport.Entry.Detail.Listing.Truncated
    assertEquals(
      StorageReport.Entry.Detail.listed(directory, names, complete).shown,
      "/data: a, b, c, d, e, f, g, h and 2 more"
    )
    assertEquals(StorageReport.Entry.Detail.listed(directory, names.take(2), complete).shown, "/data: a, b")
    assertEquals(
      StorageReport.Entry.Detail.listed(directory, names, truncated).shown,
      "/data: a, b, c, d, e, f, g, h and at least 2 more"
    )
    assertEquals(StorageReport.Entry.Detail.listed(directory, names.take(1), truncated).shown, "/data: a and more")
    assertEquals(StorageReport.Problem.unlisted(directory).shown, "/data: the directory could not be listed")
