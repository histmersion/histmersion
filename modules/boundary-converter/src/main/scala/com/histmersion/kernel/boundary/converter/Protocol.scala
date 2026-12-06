package com.histmersion.kernel.boundary.converter

import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

object Protocol:
  final case class Inspection(pages: Conversion.Pages, scanned: Conversion.Pages = Conversion.Pages(0))
      derives KindlingsJsonValueCodec:
    def inspected: Conversion.Inspection = Conversion.Inspection(pages = pages, scanned = scanned)

  final case class Image(
      name: Conversion.Image.Name,
      mime: Conversion.Image.Mime,
      base64: Conversion.Image.Base64,
      width: Option[Conversion.Image.Dimension] = None,
      height: Option[Conversion.Image.Dimension] = None,
      sha256: Option[Conversion.Image.Sha256] = None
  ) derives KindlingsJsonValueCodec:
    def image: Conversion.Image = Conversion.Image(name, mime, base64, width = width, height = height, sha256)

  final case class Document(markdown: Conversion.Markdown, pages: Conversion.Pages, images: Vector[Image])
      derives KindlingsJsonValueCodec:
    def document: Conversion.Document = Conversion.Document(markdown, pages, images.map(_.image))
