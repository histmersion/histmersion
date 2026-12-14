package com.histmersion
package server

import domain.media.assets.{Bytes, Iiif, ImageRenderer}
import kernel.boundary.text.Show.shown

import scribe.Logger

import java.util.Base64

@main def iiifNativeSmoke(): Unit =
  val bytes = Bytes.from(
    Base64.getDecoder
      .decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAQAAAADCAIAAAA7ljmRAAAAHklEQVR4nGNgYGDg4HCQkDggINAAZDNAKQgLiCCSAFJHBQFVP73VAAAAAElFTkSuQmCC"
      )
      .toVector
  )
  val budget =
    Iiif.Budget(Iiif.ByteBudget(65536), Iiif.PixelBudget(4096L), Iiif.PixelBudget(4096L), Iiif.ByteBudget(65536))
  Vector(Iiif.Format.Png, Iiif.Format.Jpeg).foreach { format =>
    val request = Iiif.Request(
      Iiif.Region.Pixels(Iiif.Coordinate(1), Iiif.Coordinate(0), Iiif.Dimension(2), Iiif.Dimension(3)),
      Iiif.Size.Exact(Iiif.Dimension(8), Iiif.Dimension(6)),
      format
    )
    val rendered = ImageRenderer
      .image(bytes, request, budget)
      .fold(problem => throw IllegalStateException(problem.toString), identity)
    val size =
      ImageRenderer.info(rendered, budget).fold(problem => throw IllegalStateException(problem.toString), identity)
    if size.width.shown != "8" || size.height.shown != "6" then
      throw IllegalStateException("native rendition dimensions")
  }
  Logger.root.info("IIIF_NATIVE_OK PNG JPEG")
