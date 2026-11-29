package com.histmersion
package api

import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilMarkdown)
type Href = Href.T

object Href:
  opaque type T = String

  given CanEqual[Href, Href] = CanEqual.derived

  val LinkSchemes: Set[String] = Set("http", "https", "mailto")

  val ImageSchemes: Set[String] = Set("http", "https")

  val RasterTypes: Set[String] = Set("png", "jpeg", "gif", "webp")

  def link(raw: String): Option[T] = checked(raw, LinkSchemes, inlineRaster = false)

  def image(raw: String): Option[T] = checked(raw, ImageSchemes, inlineRaster = true)

  extension (h: T) def address: String = h

  private val Scheme = """^([A-Za-z][A-Za-z0-9+.\-]*):""".r

  private val RasterData = """(?i)data:image/([a-z]+);base64,[A-Za-z0-9+/]+={0,2}""".r

  private def raster(address: String): Boolean =
    address match
      case RasterData(kind) => RasterTypes(kind.toLowerCase(java.util.Locale.ROOT))
      case _                => false

  private def checked(raw: String, schemes: Set[String], inlineRaster: Boolean): Option[T] =
    val inner = raw.filterNot(c => c == '\t' || c == '\n' || c == '\r')
    val start = inner.indexWhere(_ > ' ') match
      case -1 => inner.length
      case i  => i
    val end = inner.lastIndexWhere(_ > ' ') + 1
    val address = if end <= start then "" else inner.substring(start, end)
    Scheme.findPrefixMatchOf(address) match
      case Some(m) if inlineRaster && m.group(1).equalsIgnoreCase("data") && raster(address) => Some(address)
      case Some(m) if !schemes(m.group(1).toLowerCase(java.util.Locale.ROOT))                => None
      case _                                                                                 => Some(address)
