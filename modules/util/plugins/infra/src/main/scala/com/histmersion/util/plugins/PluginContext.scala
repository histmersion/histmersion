package com.histmersion
package util.plugins

import plugin.api.{
  AiProvider,
  EventCatalogue,
  Files,
  GazetteerSource,
  Http,
  LicenceReader,
  Log,
  MediaCollection,
  Pacing,
  Plugin,
  Processes,
  Registry,
  SecretVault,
  SiteTypeRefiner,
  SourceCollection,
  SourceFetcher
}

final class PluginContext(
    journal: Log,
    client: Http,
    roots: Files,
    tools: Processes,
    paced: Pacing,
    plugin: Plugin.Info.Id,
    grants: Grants,
    vaultIds: Set[Registry.Id],
    fetcherIds: Set[Registry.Id],
    collectionIds: Set[Registry.Id],
    catalogueIds: Set[Registry.Id] = Set.empty,
    gazetteerIds: Set[Registry.Id] = Set.empty,
    refinerIds: Set[Registry.Id] = Set.empty,
    mediaIds: Set[Registry.Id] = Set.empty,
    aiIds: Set[Registry.Id] = Set.empty,
    ownership: Staged.Ownership = Staged.Ownership.External
) extends Plugin.Context:
  def licences: LicenceReader = new HostLicences
  def log: Log^{this} = journal
  def http: Http^{this} = client
  def files: Files^{this} = roots
  def processes: Processes^{this} = tools
  def pacing: Pacing^{this} = paced

  val secretVaults: (Staged[SecretVault] { val scope: PluginContext.this.type })^{this} =
    new Staged[SecretVault](plugin, vaultIds, grants.admits(Grants.Extension.SecretVaults)):
      val scope: PluginContext.this.type = PluginContext.this

  val sourceFetchers: (Staged[SourceFetcher] { val scope: PluginContext.this.type })^{this} =
    new Staged[SourceFetcher](
      plugin,
      fetcherIds,
      grants.admits(Grants.Extension.SourceFetchers),
      Staged.Kind.Fetcher,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this

  val sourceCollections: (Staged[SourceCollection] { val scope: PluginContext.this.type })^{this} =
    new Staged[SourceCollection](plugin, collectionIds, grants.admits(Grants.Extension.SourceCollections)):
      val scope: PluginContext.this.type = PluginContext.this

  val eventCatalogues: (Staged[EventCatalogue] { val scope: PluginContext.this.type })^{this} =
    new Staged[EventCatalogue](
      plugin,
      catalogueIds,
      grants.admits(Grants.Extension.EventCatalogues),
      Staged.Kind.Catalogue,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this

  val gazetteerSources: (Staged[GazetteerSource] { val scope: PluginContext.this.type })^{this} =
    new Staged[GazetteerSource](
      plugin,
      gazetteerIds,
      grants.admits(Grants.Extension.GazetteerSources),
      Staged.Kind.Gazetteer,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this

  def lend[A](use: Plugin.Context^ => A): A = use(this)

  val mediaCollections: (Staged[MediaCollection] { val scope: PluginContext.this.type })^{this} =
    new Staged[MediaCollection](
      plugin,
      mediaIds,
      grants.admits(Grants.Extension.MediaCollections),
      Staged.Kind.Media,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this

  val aiProviders: (Staged[AiProvider] { val scope: PluginContext.this.type })^{this} =
    new Staged[AiProvider](
      plugin,
      aiIds,
      grants.admits(Grants.Extension.AiProviders),
      Staged.Kind.Ai,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this

  val siteTypeRefiners: (Staged[SiteTypeRefiner] { val scope: PluginContext.this.type })^{this} =
    new Staged[SiteTypeRefiner](
      plugin,
      refinerIds,
      grants.admits(Grants.Extension.SiteTypeRefiners),
      Staged.Kind.Refiner,
      ownership
    ):
      val scope: PluginContext.this.type = PluginContext.this
