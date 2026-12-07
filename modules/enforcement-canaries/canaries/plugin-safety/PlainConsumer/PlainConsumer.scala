package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.Plugin

final class PlainConsumer:
  def info(plugin: Plugin): Plugin.Info = plugin.info
