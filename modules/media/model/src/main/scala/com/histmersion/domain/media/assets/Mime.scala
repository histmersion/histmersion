package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

type Mime = Mime.T

object Mime extends Newtype[String, Pure]:
  def ofName(name: Name): Mime = carry(
    Name.text(name).toLowerCase(Locale.ROOT).reverse.takeWhile(_ != '.').reverse match
      case "png"          => "image/png"
      case "jpg" | "jpeg" => "image/jpeg"
      case "gif"          => "image/gif"
      case "webp"         => "image/webp"
      case "svg"          => "image/svg+xml"
      case _              => "application/octet-stream"
  )

  def sniffed(bytes: Bytes): Mime =
    val head = Bytes.content(bytes).take(512).toVector
    def starts(prefix: Int*): Boolean =
      head.length >= prefix.length && prefix.indices.forall(at => (head(at) & 0xff) == prefix(at))
    val latin = head.map(byte => (byte & 0xff).toChar).mkString
    val text = latin.dropWhile(_.isWhitespace).toLowerCase(Locale.ROOT)
    carry(
      if starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) then "image/png"
      else if starts(0xff, 0xd8, 0xff) then "image/jpeg"
      else if starts(0x47, 0x49, 0x46, 0x38) then "image/gif"
      else if starts(0x52, 0x49, 0x46, 0x46) && head.length >= 12 &&
        latin.slice(8, 12) == "WEBP"
      then "image/webp"
      else if starts(0x49, 0x49, 0x2a, 0x00) || starts(0x4d, 0x4d, 0x00, 0x2a) then "image/tiff"
      else if text.startsWith("<svg") || (text.startsWith("<?xml") && text.contains("<svg")) then "image/svg+xml"
      else "application/octet-stream"
    )

  private[media] def image(mime: Mime): Boolean = unwrap(mime).startsWith("image/")

  def imageType(mime: Mime): Option[Mime] =
    val normal = contentType(mime)
    Option.when(image(normal))(normal)

  private[media] def contentType(mime: Mime): Mime = carry(
    unwrap(mime).takeWhile(_ != ';').trim.toLowerCase(Locale.ROOT)
  )
