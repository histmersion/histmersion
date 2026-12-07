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

final class PluginContext(
    journal: Log,
    client: Http,
    roots: Files,
    tools: Processes,
    plugin: Plugin.Info.Id,
    grants: Grants,
    vaultIds: Set[Registry.Id],
    fetcherIds: Set[Registry.Id],
    collectionIds: Set[Registry.Id]
) extends Plugin.Context:
  def log: Log^{this} = journal
  def http: Http^{this} = client
  def files: Files^{this} = roots
  def processes: Processes^{this} = tools

  val secretVaults: (Staged[SecretVault] { val scope: PluginContext.this.type })^{this} =
    new Staged[SecretVault](plugin, vaultIds, grants.admits(Grants.Extension.SecretVaults)):
      val scope: PluginContext.this.type = PluginContext.this

  val sourceFetchers: (Staged[SourceFetcher] { val scope: PluginContext.this.type })^{this} =
    new Staged[SourceFetcher](plugin, fetcherIds, grants.admits(Grants.Extension.SourceFetchers)):
      val scope: PluginContext.this.type = PluginContext.this

  val sourceCollections: (Staged[SourceCollection] { val scope: PluginContext.this.type })^{this} =
    new Staged[SourceCollection](plugin, collectionIds, grants.admits(Grants.Extension.SourceCollections)):
      val scope: PluginContext.this.type = PluginContext.this

  def lend[A](use: Plugin.Context^ => A): A = use(this)
