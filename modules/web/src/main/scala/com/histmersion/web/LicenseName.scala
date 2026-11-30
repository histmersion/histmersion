package com.histmersion
package web

import com.histmersion.api.{Href, Html}
import com.histmersion.api.Html.html as markup

object LicenseName:

  private val Cc0 = "(?i)^CC0(?:[- ]1\\.0)?\\.?$".r
  private val Cc = "(?i)^CC[- ](BY(?:-(?:NC|SA|ND))*)(?:[- ](\\d(?:\\.\\d)?))?(?:[- ]([A-Z]{2,3}))?$".r
  private val Pdm = "(?i)^PDM(?:[- ]1\\.0)?$".r
  private val Pd = "(?i)^(?:public[- ]domain|PD)$".r

  def label(id: String): String = id.trim match
    case Cc0()               => "CC0 1.0"
    case Cc(kind, ver, port) =>
      List(
        Some("CC"),
        Some(kind.toUpperCase(java.util.Locale.ROOT)),
        Option(ver),
        Option(port).map(_.toUpperCase(java.util.Locale.ROOT))
      ).flatten.mkString(" ")
    case Pdm() => "Public Domain Mark 1.0"
    case Pd()  => "Public domain"
    case other => other

  def url(id: String): Option[String] = id.trim match
    case Cc0()                              => Some("https://creativecommons.org/publicdomain/zero/1.0/")
    case Cc(kind, ver, port) if ver != null =>
      Some(
        s"https://creativecommons.org/licenses/${kind.toLowerCase(java.util.Locale.ROOT)}/$ver/" + Option(port).fold(
          ""
        )(p => s"${p.toLowerCase(java.util.Locale.ROOT)}/")
      )
    case Pdm() => Some("https://creativecommons.org/publicdomain/mark/1.0/")
    case _     => None

  def link(id: String, recorded: Option[String]): (String, Option[String]) =
    (label(id), recorded.map(_.trim).filter(_.nonEmpty).orElse(url(id)))

  def html(id: String, recorded: Option[String]): Html =
    val (name, address) = link(id, recorded)
    address.flatMap(Href.link) match
      case Some(u) => markup"""<a class="media-license" href="$u" target="_blank" rel="noopener license">$name</a>"""
      case None    => markup"""<span class="media-license">$name</span>"""
