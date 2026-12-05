package com.histmersion.api.kernel

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.util.matching.Regex

type Href = Href.T

object Href extends Newtype[String, Pure]:
  enum Use derives CanEqual:
    case Link, Image

  def link(raw: String): Option[Href] = checked(raw, Use.Link)

  def image(raw: String): Option[Href] = checked(raw, Use.Image)

  def address(href: Href): String = unwrap(href)

  private def schemes(use: Use): Set[String] = use match
    case Use.Link  => Set("http", "https", "mailto")
    case Use.Image => Set("http", "https")

  private def rasterTypes: Set[String] = Set("png", "jpeg", "gif", "webp")

  private def scheme: Regex = """^([A-Za-z][A-Za-z0-9+.\-]*):""".r

  private def rasterData: Regex = """(?i)data:image/([a-z]+);base64,[A-Za-z0-9+/]+={0,2}""".r

  private def raster(address: String): Boolean =
    rasterData
      .unapplySeq(address)
      .flatMap(_.headOption)
      .exists(kind => rasterTypes.contains(kind.toLowerCase(Locale.ROOT)))

  private def checked(raw: String, use: Use): Option[Href] =
    val inner = raw.filterNot(char => char == '\t' || char == '\n' || char == '\r')
    val start = inner.indexWhere(_ > ' ') match
      case -1    => inner.length
      case found => found
    val end = inner.lastIndexWhere(_ > ' ') + 1
    val address = if end <= start then "" else inner.substring(start, end)
    scheme.findPrefixMatchOf(address).map(_.group(1)) match
      case Some(named) if use == Use.Image && named.equalsIgnoreCase("data") && raster(address) => Some(carry(address))
      case Some(named) if !schemes(use).contains(named.toLowerCase(Locale.ROOT))                => None
      case _                                                                                    => Some(carry(address))
