package com.histmersion
package domain.media.assets

import munit.FunSuite

final class FiguresSuite extends FunSuite:
  test("folder figures filter by MIME and byte limit and measure the master's truncated PNG header"):
    val png = Array.fill[Byte](24)(0)
    val _ = Array[Byte](0x89.toByte, 'P', 'N', 'G', 13, 10, 26, 10).copyToArray(png)
    png(19) = 40
    png(23) = 30
    val files = Vector(
      FigureHeader(Name.safe("b.txt"), Bytes.from(Vector[Byte](4, 5))),
      FigureHeader(Name.safe("z.png"), Bytes.from(png.toVector)),
      FigureHeader(Name.safe("a b.jpg"), Bytes.from(Vector.fill[Byte](64)(0))),
      FigureHeader(Name.safe("e.png"), Bytes.from(Vector.empty[Byte]))
    ).map(_.measured)
    val found = NewFigure.select(files, Bytes.Limit(32L))
    assertEquals(
      found.map(f => (Name.text(f.name), f.mime, f.width, f.height)),
      Vector(("z.png", Mime("image/png"), Some(NewFigure.Width(40)), Some(NewFigure.Height(30))))
    )
    assertEquals(NewFigure.select(files, Bytes.Limit(1024L)).map(f => Name.text(f.name)), Vector("a-b.jpg", "z.png"))
    assertEquals(NewFigure.select(files, Bytes.Limit(0L)), Vector.empty)
