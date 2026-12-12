package com.histmersion.util.plugins.canary

import com.histmersion.plugin.api.{Plugin, Settings}

final class Unguarded(plugins: List[Plugin]):
  def registered(settings: Settings, context: Plugin.Context): List[Boolean] =
    plugins.map(plugin => plugin.register(settings, context).isRight)
