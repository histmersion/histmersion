package com.histmersion
package server

import config.settings.Ui
import kernel.boundary.text.Show.shown

import java.util.Locale

enum PageTheme(val word: String) derives CanEqual:
  case System extends PageTheme("system")
  case Light extends PageTheme("light")
  case Dark extends PageTheme("dark")

object PageTheme:
  def of(theme: Ui.Theme): PageTheme =
    val written = theme.shown.trim.toLowerCase(Locale.ROOT)
    values.find(_.word == written).getOrElse(System)

  def mark: String = "{{theme}}"
