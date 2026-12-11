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
    val report = StorageReport(Vector(entry), Vector.empty, Vector(StorageReport.Problem("an unreadable entry")))
    val rendered = StorageReport.markdown(report).shown
    assert(rendered.contains("at least 2.0 kB"))
    assert(rendered.contains("cache/basemap"))
    assert(rendered.contains("vector 2.0 kB"))
    assert(rendered.contains("histmersion basemap rm"))
    assert(rendered.contains("problem: an unreadable entry"))
