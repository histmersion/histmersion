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
    if section == SettingsSection.Plugins then byPlugin(described, fields)
    else Option.when(fields.nonEmpty)(Page.Section(described.id, described.doc, fields)).toVector
  }

  private def byPlugin(described: Page.Section, fields: Vector[Field]): Vector[Page.Section] =
    def plugin(field: Field): String = summon[DomValue[Field.Key]].write(field.key).split('.').slice(2, 3).mkString
    def enabledFirst(field: Field): Boolean = !summon[DomValue[Field.Key]].write(field.key).endsWith(".enabled")
    fields.map(plugin).distinct.flatMap { id =>
      val own = fields.filter(field => plugin(field) == id).sortBy(enabledFirst)
      summon[DomValue[Field.Section]].read(id) match
        case Right(named) if id.nonEmpty => Vector(Page.Section(named, described.doc, own))
        case Right(_) | Left(_)          => Vector(Page.Section(described.id, described.doc, own))
    }
