package com.histmersion
package util.plugins

import domain.kernel.contribution.PluginContribution
import plugin.api.{Plugin, Registry}

final case class KnownContributions(entries: Vector[KnownContributions.Entry]):
  def reserved(kind: PluginContribution.Kind): Set[Registry.Id] = entries.filter(_.kind == kind).map(_.id).toSet

  def staged(kind: Staged.Kind): Set[Registry.Id] = kind.contribution.fold(Set.empty[Registry.Id])(reserved)

  def plugins: Map[PluginContribution, PluginContribution.Plugin] =
    entries.flatMap(entry => entry.plugin.map(plugin => entry.contribution -> KnownContributions.named(plugin))).toMap

object KnownContributions:
  final case class Entry(kind: PluginContribution.Kind, id: Registry.Id, plugin: Option[Plugin.Info.Id]):
    def contribution: PluginContribution = PluginContribution(kind, PluginContribution.Id.lift.rewrapped(id))

  def named(plugin: Plugin.Info.Id): PluginContribution.Plugin = PluginContribution.Plugin.lift.rewrapped(plugin)

  def contributed(kind: PluginContribution.Kind, id: Registry.Id): PluginContribution =
    PluginContribution(kind, PluginContribution.Id.lift.rewrapped(id))

  private def by(kind: PluginContribution.Kind, plugin: Plugin.Info.Id)(ids: Registry.Id*): Vector[Entry] =
    ids.toVector.map(Entry(kind, _, Some(plugin)))

  private def hosts(kind: PluginContribution.Kind)(ids: Registry.Id*): Vector[Entry] =
    ids.toVector.map(Entry(kind, _, None))

  def firstParty: KnownContributions = KnownContributions(
    by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("archive-org"))(Registry.Id("archive-org")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("oa-unpaywall"))(Registry.Id("unpaywall")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("oa-core"))(Registry.Id("core")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("oa-openalex"))(Registry.Id("openalex")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("oa-landing"))(Registry.Id("landing")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("pmc"))(Registry.Id("pmc"), Registry.Id("pmc-text")) ++
      by(PluginContribution.Kind.Fetcher, Plugin.Info.Id("arxiv"))(Registry.Id("arxiv")) ++
      by(PluginContribution.Kind.Collection, Plugin.Info.Id("archive-org"))(Registry.Id("archive-org")) ++
      by(PluginContribution.Kind.Collection, Plugin.Info.Id("calibre"))(Registry.Id("calibre")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-anthropic"))(Registry.Id("anthropic")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-openai"))(Registry.Id("openai")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-local"))(Registry.Id("local")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-claude-code"))(Registry.Id("claude-code")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-codex"))(Registry.Id("codex")) ++
      by(PluginContribution.Kind.Ai, Plugin.Info.Id("ai-opencode"))(Registry.Id("opencode")) ++
      by(PluginContribution.Kind.Refiner, Plugin.Info.Id("events-wikidata"))(Registry.Id("wikidata")) ++
      by(PluginContribution.Kind.Catalogue, Plugin.Info.Id("events-gvp"))(Registry.Id("gvp")) ++
      by(PluginContribution.Kind.Catalogue, Plugin.Info.Id("events-noaa"))(Registry.Id("noaa")) ++
      by(PluginContribution.Kind.Catalogue, Plugin.Info.Id("events-wikidata"))(Registry.Id("wikidata")) ++
      hosts(PluginContribution.Kind.Catalogue)(
        Registry.Id("smithsonian"),
        Registry.Id("volcano"),
        Registry.Id("ncei"),
        Registry.Id("wd")
      ) ++
      by(PluginContribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-cliopatria"))(Registry.Id("cliopatria")) ++
      by(PluginContribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-awmc"))(Registry.Id("awmc")) ++
      by(PluginContribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-chronontology"))(Registry.Id("chronontology")) ++
      hosts(PluginContribution.Kind.Gazetteer)(
        Registry.Id("land"),
        Registry.Id("periodo"),
        Registry.Id("geonames"),
        Registry.Id("wikidata"),
        Registry.Id("lpf"),
        Registry.Id("tgn")
      ) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-wikidata"))(Registry.Id("wikidata")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-depicts"))(Registry.Id("depicts")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-met"))(Registry.Id("met")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-cleveland"))(Registry.Id("cleveland")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-aic"))(Registry.Id("aic")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-loc"))(Registry.Id("loc")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-pleiades"))(Registry.Id("pleiades")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-opencontext"))(Registry.Id("opencontext")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-smithsonian"))(Registry.Id("smithsonian")) ++
      by(PluginContribution.Kind.Media, Plugin.Info.Id("media-europeana"))(Registry.Id("europeana"))
  )
