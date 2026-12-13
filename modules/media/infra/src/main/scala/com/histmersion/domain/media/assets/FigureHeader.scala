package com.histmersion
package domain.media.assets

import kernel.boundary.raster.ImageHeader

final case class FigureHeader(name: Name, bytes: Bytes):
  def measured: NewFigure.File =
    val header = ImageHeader.measure(Bytes.vector(bytes))
    NewFigure.File(
      name,
      bytes,
      header.map(h => NewFigure.Width.of(ImageHeader.Width.int(h.width))),
      header.map(h => NewFigure.Height.of(ImageHeader.Height.int(h.height)))
    )

object FigureHeader extends NewFigure.Measure:
  def file(name: Name, bytes: Bytes): NewFigure.File = FigureHeader(name, bytes).measured
