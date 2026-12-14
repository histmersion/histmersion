package com.histmersion
package kernel.boundary.converter

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.http.{Client, Status, Url}
import util.storage.Content

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import scala.math.{max, min}

object Conversion:
  final case class Upload(filename: Filename, content: Content, quality: Quality)
  final case class Thumbnail(mime: Image.Mime, base64: Image.Base64, width: Image.Dimension, height: Image.Dimension)
      derives KindlingsJsonValueCodec
  enum Quality derives CanEqual:
    case Fast, High

  final case class Settings(
      url: Url,
      minimum: Client.Seconds,
      textRate: Seconds,
      qualityRate: Seconds,
      scannedRate: Seconds,
      dpi: Dpi,
      maxImage: Pixels
  )

  type Filename = Filename.T
  object Filename extends Newtype[String, Pure]:
    extension (name: Filename)
      private[converter] def safe: String =
        val cleaned = unwrap(name)
          .replace('\\', '/')
          .split('/')
          .lastOption
          .getOrElse("upload.pdf")
          .map(char => if char.isLetterOrDigit || ".-_".contains(char) then char else '-')
          .stripPrefix("-")
        if cleaned.isEmpty then "upload.pdf" else cleaned

  type Markdown = Markdown.T
  object Markdown extends Newtype[String, Pure]
  type Pages = Pages.T
  object Pages extends Newtype[Int, Pure]:
    private[converter] def scaled(count: Option[Inspection], quality: Quality, settings: Settings): Client.Seconds =
      def rate(value: Seconds): Long = value.count
      val scaled = count.fold(0L) { inspected =>
        val pages = max(0, unwrap(inspected.pages)).toLong
        val scanned = max(0L, min(unwrap(inspected.scanned).toLong, pages))
        if quality == Quality.High then pages * rate(settings.qualityRate)
        else
          (pages - scanned) * rate(settings.textRate) + scanned * max(
            rate(settings.textRate),
            rate(settings.scannedRate)
          )
      }
      val minimum: Seconds = Seconds.lift.carried(settings.minimum)
      Seconds.budget(max(rate(minimum), max(1L, scaled)))

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    extension (seconds: Seconds) private[converter] def count: Long = max(0L, unwrap(seconds))
    private[converter] def budget(seconds: Long): Client.Seconds =
      val budget: T = carry(seconds)
      Client.Seconds.lift.parsed(budget).getOrElse(Client.Seconds(1L))
  type Dpi = Dpi.T
  object Dpi extends Newtype[Int, Positive]:
    extension (dpi: Dpi) private[converter] def text: String = unwrap(dpi).toString
  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Positive]:
    extension (pixels: Pixels) private[converter] def text: String = unwrap(pixels).toString

  final case class Inspection(pages: Pages, scanned: Pages = Pages(0))
  final case class Document(markdown: Markdown, pages: Pages, images: Vector[Image])
  final case class Image(
      name: Image.Name,
      mime: Image.Mime,
      base64: Image.Base64,
      width: Option[Image.Dimension] = None,
      height: Option[Image.Dimension] = None,
      sha256: Option[Image.Sha256] = None
  )
  object Image:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Mime = Mime.T
    object Mime extends Newtype[String, Pure]
    type Base64 = Base64.T
    object Base64 extends Newtype[String, Pure]
    type Dimension = Dimension.T
    object Dimension extends Newtype[Int, Pure]
    type Sha256 = Sha256.T
    object Sha256 extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[converter] def of(content: Content): Detail = carry(content.text.take(400))

  enum Problem extends KernelProblem derives CanEqual:
    case Refused(url: Url, status: Status, detail: Detail)
    case Unreadable(url: Url, detail: Detail)
    def outcome: Outcome = Outcome.Unavailable
