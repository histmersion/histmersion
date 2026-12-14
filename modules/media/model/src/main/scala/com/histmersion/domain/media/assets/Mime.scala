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

  private[media] def image(mime: Mime): Boolean = unwrap(mime).startsWith("image/")

  def imageType(mime: Mime): Option[Mime] =
    val normal = contentType(mime)
    Option.when(image(normal))(normal)

  private[media] def contentType(mime: Mime): Mime = carry(
    unwrap(mime).takeWhile(_ != ';').trim.toLowerCase(Locale.ROOT)
  )
