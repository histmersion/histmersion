package com.histmersion
package util.plugins

import domain.kernel.contribution.Contribution
import plugin.api.{Plugin, Registry}

final case class KnownContributions(entries: Vector[KnownContributions.Entry]):
  def reserved(kind: Contribution.Kind): Set[Registry.Id] = entries.filter(_.kind == kind).map(_.id).toSet

  def plugins: Map[Contribution, Contribution.Plugin] =
    entries.flatMap(entry => entry.plugin.map(plugin => entry.contribution -> KnownContributions.named(plugin))).toMap

object KnownContributions:
  final case class Entry(kind: Contribution.Kind, id: Registry.Id, plugin: Option[Plugin.Info.Id]):
    def contribution: Contribution = Contribution(kind, Contribution.Id.lift.rewrapped(id))

  def named(plugin: Plugin.Info.Id): Contribution.Plugin = Contribution.Plugin.lift.rewrapped(plugin)

  def contributed(kind: Contribution.Kind, id: Registry.Id): Contribution =
    Contribution(kind, Contribution.Id.lift.rewrapped(id))

  private def by(kind: Contribution.Kind, plugin: Plugin.Info.Id)(ids: Registry.Id*): Vector[Entry] =
    ids.toVector.map(Entry(kind, _, Some(plugin)))

  private def hosts(kind: Contribution.Kind)(ids: Registry.Id*): Vector[Entry] =
    ids.toVector.map(Entry(kind, _, None))

  def firstParty: KnownContributions = KnownContributions(
    by(Contribution.Kind.Fetcher, Plugin.Info.Id("archive-org"))(Registry.Id("archive-org")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("oa-unpaywall"))(Registry.Id("unpaywall")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("oa-core"))(Registry.Id("core")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("oa-openalex"))(Registry.Id("openalex")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("oa-landing"))(Registry.Id("landing")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("pmc"))(Registry.Id("pmc"), Registry.Id("pmc-text")) ++
      by(Contribution.Kind.Fetcher, Plugin.Info.Id("arxiv"))(Registry.Id("arxiv")) ++
      by(Contribution.Kind.Collection, Plugin.Info.Id("archive-org"))(Registry.Id("archive-org")) ++
      by(Contribution.Kind.Collection, Plugin.Info.Id("calibre"))(Registry.Id("calibre")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-anthropic"))(Registry.Id("anthropic")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-openai"))(Registry.Id("openai")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-local"))(Registry.Id("local")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-claude-code"))(Registry.Id("claude-code")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-codex"))(Registry.Id("codex")) ++
      by(Contribution.Kind.Ai, Plugin.Info.Id("ai-opencode"))(Registry.Id("opencode")) ++
      by(Contribution.Kind.Refiner, Plugin.Info.Id("events-wikidata"))(Registry.Id("wikidata")) ++
      by(Contribution.Kind.Catalogue, Plugin.Info.Id("events-gvp"))(Registry.Id("gvp")) ++
      by(Contribution.Kind.Catalogue, Plugin.Info.Id("events-noaa"))(Registry.Id("noaa")) ++
      by(Contribution.Kind.Catalogue, Plugin.Info.Id("events-wikidata"))(Registry.Id("wikidata")) ++
      hosts(Contribution.Kind.Catalogue)(
        Registry.Id("smithsonian"),
        Registry.Id("volcano"),
        Registry.Id("ncei"),
        Registry.Id("wd")
      ) ++
      by(Contribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-cliopatria"))(Registry.Id("cliopatria")) ++
      by(Contribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-awmc"))(Registry.Id("awmc")) ++
      by(Contribution.Kind.Gazetteer, Plugin.Info.Id("gazetteer-chronontology"))(Registry.Id("chronontology")) ++
      hosts(Contribution.Kind.Gazetteer)(
        Registry.Id("land"),
        Registry.Id("periodo"),
        Registry.Id("geonames"),
        Registry.Id("wikidata"),
        Registry.Id("lpf"),
        Registry.Id("tgn")
      ) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-wikidata"))(Registry.Id("wikidata")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-depicts"))(Registry.Id("depicts")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-met"))(Registry.Id("met")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-cleveland"))(Registry.Id("cleveland")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-aic"))(Registry.Id("aic")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-loc"))(Registry.Id("loc")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-pleiades"))(Registry.Id("pleiades")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-opencontext"))(Registry.Id("opencontext")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-smithsonian"))(Registry.Id("smithsonian")) ++
      by(Contribution.Kind.Media, Plugin.Info.Id("media-europeana"))(Registry.Id("europeana"))
  )

  def directory(set: PluginSet, known: KnownContributions): Contribution.Directory =
    def installed[A](kind: Contribution.Kind, contributions: Vector[Staged.Contribution[A]]) =
      contributions.map(c => contributed(kind, c.id) -> named(c.plugin))
    Contribution.Directory.of(
      installed = (installed(Contribution.Kind.Fetcher, set.fetchers) ++
        installed(Contribution.Kind.Collection, set.collections) ++
        installed(Contribution.Kind.Catalogue, set.catalogues) ++
        installed(Contribution.Kind.Gazetteer, set.gazetteers) ++
        installed(Contribution.Kind.Refiner, set.refiners) ++
        installed(Contribution.Kind.Media, set.media) ++
        installed(Contribution.Kind.Ai, set.ai) ++
        installed(Contribution.Kind.Vault, set.vaults)).toMap,
      known = known.plugins
    )
