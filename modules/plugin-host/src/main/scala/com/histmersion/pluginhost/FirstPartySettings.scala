package com.histmersion
package pluginhost

import com.histmersion.config.{ConfigReload, HotPlan}
import com.histmersion.plugin.Plugin
import org.ekrich.config.{Config, ConfigFactory}

import scala.util.Try
import com.histmersion.lint.{tolerated, LintRule}

final case class FirstPartySettings(plugin: Plugin.Info.Id, paths: List[ConfigReload.Key]):

  def readsHostKey(changed: ConfigReload.Key): Boolean = paths.exists(HotPlan.keyMatches(changed, _))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fallback(host: Config): Config =
    paths.foldLeft(ConfigFactory.empty) { (acc, path) =>
      Try(Option.when(host.hasPathOrNull(path.value))(host.getValue(path.value))).toOption.flatten
        .fold(acc)(v => acc.withValue(path.value.stripPrefix(FirstPartySettings.Root + "."), v))
    }

object FirstPartySettings:
  val Root = "histmersion"

  val ClientKeys: List[ConfigReload.Key] =
    List(ConfigReload.Key("histmersion.acquire"), ConfigReload.Key("histmersion.media.max-retry-after-seconds"))

  private val fetcher = ClientKeys
  private val unpaywallContact = ConfigReload.Key(s"${PluginHost.Root}.oa-unpaywall.contact-email")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def entry(id: String, paths: List[ConfigReload.Key]): FirstPartySettings =
    FirstPartySettings(Plugin.Info.Id(id), paths)

  private val Media = ConfigReload.Key("histmersion.media")

  /** The first-party plugins and what each reads of the host's settings. The command-line AI runtimes read their
    * settings at each use, from the host (until they move into plugins of their own): no path, and a host key never
    * rebuilds them.
    */
  val all: List[FirstPartySettings] =
    List("archive-org", "oa-unpaywall", "oa-core", "oa-openalex", "pmc", "arxiv").map(entry(_, fetcher)) ++
      List(
        entry("oa-landing", fetcher :+ unpaywallContact),
        entry(
          "events-gvp",
          List(ConfigReload.Key("histmersion.events.gvp"), ConfigReload.Key("histmersion.events.min-year"))
        ),
        entry("events-noaa", List(ConfigReload.Key("histmersion.events.noaa"))),
        entry("events-wikidata", List(ConfigReload.Key("histmersion.events.wikidata")))
      ) ++
      List(
        "media-wikidata",
        "media-depicts",
        "media-met",
        "media-cleveland",
        "media-aic",
        "media-loc",
        "media-pleiades",
        "media-opencontext",
        "media-smithsonian",
        "media-europeana"
      ).map(entry(_, List(Media))) ++
      List(
        "ai-claude-code",
        "ai-codex",
        "ai-opencode"
      ).map(entry(_, Nil)) ++
      List("gazetteer-cliopatria", "gazetteer-awmc", "gazetteer-chronontology").map(entry(_, Nil)) ++
      List("anthropic", "openai", "local").map(n =>
        entry(s"ai-$n", List(ConfigReload.Key(s"histmersion.agents.providers.$n")))
      ) ++
      List(entry("calibre", Nil))

  private val byId: Map[Plugin.Info.Id, FirstPartySettings] = all.map(s => s.plugin -> s).toMap

  def of(plugin: Plugin.Info.Id): Option[FirstPartySettings] = byId.get(plugin)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def hostKeys: List[ConfigReload.Key] =
    (ClientKeys ++ all.flatMap(_.paths)).distinct.filterNot(k =>
      HotPlan.keyMatches(k, ConfigReload.Key(PluginHost.Root))
    )

  def rebuilds(plugin: Plugin.Info.Id, changed: ConfigReload.Key): Boolean =
    of(plugin).fold(ClientKeys.exists(HotPlan.keyMatches(changed, _)))(_.readsHostKey(changed))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def hostView(merged: Config, user: Config, env: Config, plugins: List[Plugin]): Config =
    plugins.filter(p => byId.contains(p.info.id)).foldLeft(merged) { (view, p) =>
      val id = p.info.id
      val effective = PluginHost.defaults(p).flatMap(d => PluginHost.block(user, d, env, id))
      effective.fold(_ => view, b => view.withValue(s"${PluginHost.Root}.$id", b.root))
    }

  def fallback(plugin: Plugin.Info.Id, host: Config): Config = of(plugin).fold(ConfigFactory.empty)(_.fallback(host))
