package com.histmersion
package domain.media.assets

import kernel.boundary.raster.Image.Header

import io.scalaland.chimney.dsl.*

final case class FigureHeader(name: Name, bytes: Bytes):
  def measured: NewFigure.File =
    val header = Header.measure(Bytes.vector(bytes))
    NewFigure.File(
      name,
      bytes,
      header.map(h => h.width.transformInto[NewFigure.Width]),
      header.map(h => h.height.transformInto[NewFigure.Height])
    )

object FigureHeader extends NewFigure.Measure:
  def file(name: Name, bytes: Bytes): NewFigure.File = FigureHeader(name, bytes).measured
