package com.histmersion.web.shell

enum SettingsSection(val slug: String, val label: String) derives CanEqual:
  case General extends SettingsSection("general", "General")
  case Data extends SettingsSection("data", "Data")
  case Finders extends SettingsSection("finders", "Finders")
  case Agents extends SettingsSection("agents", "Agents")
  case Keys extends SettingsSection("keys", "Keys")
  case Calibre extends SettingsSection("calibre", "Calibre")
  case Backups extends SettingsSection("backups", "Backups")
  case Plugins extends SettingsSection("plugins", "Plugins")
  case People extends SettingsSection("people", "People and access")
  case Advanced extends SettingsSection("advanced", "Advanced")
  case Credits extends SettingsSection("credits", "Credits")
  case About extends SettingsSection("about", "About")
