package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Plugin, Settings}

final class Registration(plugin: Plugin):
  def registered(settings: Settings, context: Plugin.Context): Boolean = plugin.register(settings, context).isRight
