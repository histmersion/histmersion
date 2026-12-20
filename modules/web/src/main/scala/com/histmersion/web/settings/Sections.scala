package com.histmersion
package web.settings

import api.settings.{Field, Page}
import kernel.boundary.dom.DomValue
import web.shell.SettingsSection

object Sections:
  def home(field: Field): SettingsSection =
    if field.credential.isDefined then SettingsSection.Keys
    else
      summon[DomValue[Field.Section]].write(field.section) match
        case "ui" | "setup" => SettingsSection.General
        case "basemap" | "gazetteer" | "places" | "periods" | "events" | "media" | "data" | "init" =>
          SettingsSection.Data
        case "acquire"                       => SettingsSection.Finders
        case "agents"                        => SettingsSection.Agents
        case "cli" | "converter" | "bundles" => SettingsSection.Calibre
        case "backups"                       => SettingsSection.Backups
        case "plugins"                       => SettingsSection.Plugins
        case "people"                        => SettingsSection.People
        case _                               => SettingsSection.Advanced

  def in(page: Page, section: SettingsSection): Vector[Page.Section] = page.sections.flatMap { described =>
    val fields = described.fields.filter(field => home(field) == section)
    Option.when(fields.nonEmpty)(Page.Section(described.id, described.doc, fields))
  }
