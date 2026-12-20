package com.histmersion
package web.explore

import java.util.Locale

enum MapTone derives CanEqual:
  case Light, Dark

object MapTone:
  def configured(text: String): MapTone = if text.trim.toLowerCase(Locale.ROOT) == "dark" then Dark else Light
