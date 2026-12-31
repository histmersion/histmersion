package com.histmersion
package web.shell

import api.settings.{Change, Field, Page, Write}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.{readAttribute, writeAttribute}
import web.widgets.Icon

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.document

import java.util.Locale

enum Theme(val label: String, val stored: Option[Change.Value], val chosen: Theme.Chosen) derives CanEqual:
  case System extends Theme(label = "Theme: follows the system", stored = None, chosen = Theme.Chosen("system"))
  case Light extends Theme(label = "Theme: light", stored = Some(Change.Value("light")), chosen = Theme.Chosen("light"))
  case Dark extends Theme(label = "Theme: dark", stored = Some(Change.Value("dark")), chosen = Theme.Chosen("dark"))

  def next: Theme = this match
    case System => Light
    case Light  => Dark
    case Dark   => System

  def icon: Icon = this match
    case System => Icon.ThemeSystem
    case Light  => Icon.ThemeLight
    case Dark   => Icon.ThemeDark

  def tooltip: String =
    val following = next match
      case System => "the system's setting"
      case Light  => "light"
      case Dark   => "dark"
    s"$label. Click for $following."

object Theme:
  type Chosen = Chosen.T
  object Chosen extends Newtype[String, Pure]

  def attribute: String = "data-theme"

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
      reload = Write.Reload(literal = true)
    )

  def shown(theme: Theme): Unit = document.documentElement.writeAttribute(attribute, theme.chosen)

  def served(): Theme = document.documentElement.readAttribute[Chosen](attribute).flatMap(_.toOption) match
    case Some(chosen) => values.find(_.chosen == chosen).getOrElse(System)
    case None         => System
