package com.histmersion.util.plugins.canary

import com.histmersion.plugin.api.{Plugin, Settings}

final class Unguarded(plugin: Plugin):
  def registered(settings: Settings, context: Plugin.Context): Boolean = plugin.register(settings, context).isRight
