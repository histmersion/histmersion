package com.histmersion.util.plugins

import com.histmersion.plugin.api.{
  Files,
  Http,
  Log,
  Plugin,
  Processes,
  Registry,
  SecretVault,
  SourceCollection,
  SourceFetcher
}

final case class PluginContext(
    log: Log,
    http: Http,
    files: Files,
    processes: Processes,
    secretVaults: Registry[SecretVault],
    sourceFetchers: Registry[SourceFetcher],
    sourceCollections: Registry[SourceCollection]
) extends Plugin.Context
