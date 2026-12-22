package com.histmersion
package web.pages

import api.settings.{Change, Field, Page, Write}
import kernel.boundary.dom.DomValue

import java.util.Locale

enum TextWidth(val label: String, val stored: Option[Change.Value]) derives CanEqual:
  case Reading extends TextWidth(label = "Reading width", stored = None)
  case Wide extends TextWidth(label = "Page wide", stored = Some(Change.Value("wide")))

object TextWidth:
  def key: Field.Key = Field.Key("histmersion.ui.page-width")

  def of(effective: Option[Field.Value]): TextWidth =
    val written = effective.map(value =>
      summon[DomValue[Field.Value]].write(value).trim.stripPrefix("\"").stripSuffix("\"").trim.toLowerCase(Locale.ROOT)
    )
    values
      .find(width => width.stored.map(summon[DomValue[Change.Value]].write).exists(written.contains))
      .getOrElse(Reading)

  def chosen(page: Page): TextWidth =
    of(page.sections.flatMap(_.fields).find(_.key == key).flatMap(_.effective))

  def write(width: TextWidth): Write =
    Write(
      changes = Vector(Change(key, width.stored)),
      version = None,
      literalConsent = Write.LiteralConsent(literal = false),
      reload = Write.Reload(literal = false)
    )
