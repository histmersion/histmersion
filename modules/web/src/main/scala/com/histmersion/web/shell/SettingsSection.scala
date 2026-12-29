package com.histmersion
package web.shell

enum SettingsSection(val slug: String, val label: String, val rarity: SettingsSection.Rarity) derives CanEqual:
  case General extends SettingsSection("general", "General", SettingsSection.Rarity.Common)
  case Data extends SettingsSection("data", "Data and downloads", SettingsSection.Rarity.Common)
  case Finders extends SettingsSection("sources", "Where to look for sources", SettingsSection.Rarity.Common)
  case Agents extends SettingsSection("ai", "AI agents", SettingsSection.Rarity.Common)
  case Keys extends SettingsSection("keys", "Keys and passwords", SettingsSection.Rarity.Common)
  case Calibre extends SettingsSection("calibre", "Calibre and files", SettingsSection.Rarity.Common)
  case Backups extends SettingsSection("backups", "Backups", SettingsSection.Rarity.Common)
  case Plugins extends SettingsSection("plugins", "Plugins", SettingsSection.Rarity.Common)
  case People extends SettingsSection("people", "People and access", SettingsSection.Rarity.Rare)
  case Advanced extends SettingsSection("advanced", "Advanced (all settings)", SettingsSection.Rarity.Rare)
  case Credits extends SettingsSection("credits", "Credits and licences", SettingsSection.Rarity.Rare)
  case About extends SettingsSection("about", "About Histmersion", SettingsSection.Rarity.Rare)

  def lead: Option[String] = this match
    case General => Some("How Histmersion looks and where the map opens.")
    case Finders => Some("Where Histmersion looks for the free, legal copy of a paper you add.")
    case Agents  => Some("Research agents that read, enrich and write for you — optional.")
    case Keys    => Some("Keys and passwords: whether each is set, and where it is kept. Never the key itself.")
    case Calibre => Some("The Calibre library that keeps your originals, and the server's folders.")
    case Backups => Some("Copies of the database, kept on this computer.")
    case Plugins => Some("What the plugins add, each on or off.")
    case Data | People | Advanced | Credits | About => None

object SettingsSection:
  enum Rarity derives CanEqual:
    case Common, Rare

  def rarelyNeeded: String = "Rarely needed"
