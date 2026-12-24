package com.histmersion
package web.shell

import api.settings.{Change, Field, Page, Write}
import kernel.boundary.dom.DomValue

import org.scalajs.dom.{document, CSSMediaRule, CSSStyleSheet}

import java.util.Locale

import scala.scalajs.js.JavaScriptException

enum Theme(val label: String, val stored: Option[Change.Value], val media: String) derives CanEqual:
  case System extends Theme(label = "Theme: follows the system", stored = None, media = Theme.darkQuery)
  case Light extends Theme(label = "Theme: light", stored = Some(Change.Value("light")), media = "not all")
  case Dark extends Theme(label = "Theme: dark", stored = Some(Change.Value("dark")), media = "all")

  def next: Theme = this match
    case System => Light
    case Light  => Dark
    case Dark   => System

  def mark: String = this match
    case System => "◐"
    case Light  => "☀"
    case Dark   => "☾"

  def tooltip: String =
    val following = next match
      case System => "the system's setting"
      case Light  => "light"
      case Dark   => "dark"
    s"$label. Click for $following."

object Theme:
  def darkQuery: String = "(prefers-color-scheme: dark)"

  def key: Field.Key = Field.Key("histmersion.ui.theme")

  def of(effective: Option[Field.Value]): Theme =
    val written = effective.map(value =>
      summon[DomValue[Field.Value]].write(value).trim.stripPrefix("\"").stripSuffix("\"").trim.toLowerCase(Locale.ROOT)
    )
    values
      .find(theme => theme.stored.map(summon[DomValue[Change.Value]].write).exists(written.contains))
      .getOrElse(System)

  def chosen(page: Page): Theme = of(page.sections.flatMap(_.fields).find(_.key == key).flatMap(_.effective))

  def write(theme: Theme): Write =
    Write(
      changes = Vector(Change(key, theme.stored)),
      version = None,
      literalConsent = Write.LiteralConsent(literal = false),
      reload = Write.Reload(literal = false)
    )

  def governs(media: String): Boolean =
    values.exists(theme => normalisedMedia(theme.media) == normalisedMedia(media))

  def normalisedMedia(media: String): String = media.replace(" ", "").toLowerCase(Locale.ROOT)

  def shown(theme: Theme): Unit =
    val sheets = document.styleSheets
    (0 until sheets.length).foreach { index =>
      sheets(index) match
        case sheet: CSSStyleSheet =>
          try
            val rules = sheet.cssRules
            (0 until rules.length).foreach { at =>
              rules(at) match
                case rule: CSSMediaRule if governs(rule.media.mediaText) => redirect(rule, theme)
                case _                                                   => ()
            }
          catch case _: JavaScriptException => ()
        case _ => ()
    }

  private def redirect(rule: CSSMediaRule, theme: Theme): Unit =
    val media = rule.media
    if normalisedMedia(media.mediaText) != normalisedMedia(theme.media) then
      val before = (0 until media.length).map(index => media(index)).toVector
      media.appendMedium(theme.media)
      before.filter(medium => normalisedMedia(medium) != normalisedMedia(theme.media)).foreach(media.deleteMedium)
