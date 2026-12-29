package com.histmersion
package server

import config.plugins.PluginsConfig
import config.settings.ReferenceConf
import util.plugins.PluginSet
import util.runtime.Live
import util.settings.{Catalogue, Setting}

final class DeclaredPluginSettings(plugins: Live[PluginSet], loader: ClassLoader) extends Catalogue.Plugins:
  def declared: Vector[Setting] =
    plugins.current.plugins.flatMap(entry =>
      PluginsConfig.declared(entry.info.id, loader).toVector.flatMap(ReferenceConf.declared)
    )
