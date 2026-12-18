package com.histmersion
package util.storage.inspection

import munit.FunSuite

final class MeasurementSuite extends FunSuite:
  private def measured(bytes: Measurement.Bytes, files: Measurement.Files, kind: Measurement.Kind): Measurement =
    Measurement(
      bytes = bytes,
      files = files,
      kind = kind,
      partial = Measurement.Partial.Whole,
      unreadable = Measurement.Unreadable(0L)
    )

  test("a total sums the present parts and is there when any part is"):
    val total = Measurement.total(
      Vector(
        measured(bytes = Measurement.Bytes(10L), files = Measurement.Files(1L), kind = Measurement.Kind.File),
        measured(bytes = Measurement.Bytes(0L), files = Measurement.Files(0L), kind = Measurement.Kind.Missing),
        measured(bytes = Measurement.Bytes(30L), files = Measurement.Files(4L), kind = Measurement.Kind.Directory)
      )
    )
    assertEquals(
      total,
      Measurement(
        bytes = Measurement.Bytes(40L),
        files = Measurement.Files(5L),
        kind = Measurement.Kind.Directory,
        partial = Measurement.Partial.Whole,
        unreadable = Measurement.Unreadable(0L)
      )
    )

  test("a total of nothing present is missing, and one partial or unreadable part marks the whole"):
    assertEquals(Measurement.total(Vector.empty).kind, Measurement.Kind.Missing)
    val limited = Measurement(
      bytes = Measurement.Bytes(5L),
      files = Measurement.Files(1L),
      kind = Measurement.Kind.Directory,
      partial = Measurement.Partial.Partial,
      unreadable = Measurement.Unreadable(2L)
    )
    val file = measured(bytes = Measurement.Bytes(1L), files = Measurement.Files(1L), kind = Measurement.Kind.File)
    val total = Measurement.total(Vector(file, limited))
    assertEquals((total.partial, total.unreadable), (Measurement.Partial.Partial, Measurement.Unreadable(2L)))
