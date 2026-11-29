package com.histmersion
package util.plugins

import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence
import com.histmersion.plugin.Header

import com.histmersion.pluginhost.{FirstPartySettings, Generation, HostServices, PluginHost, Registries, ReservedNames}

import com.histmersion.config.{AppConfig, ConfigReload, HotPlan, LoadedConfig}
import com.histmersion.util.settings.SettingsService
import com.histmersion.api.plugins.{PluginSet, PluginState, PluginStatus}
import org.ekrich.config.{ConfigFactory, ConfigUtil}
import hearth.kindlings.optics.syntax.*
import scala.jdk.CollectionConverters.*
import com.histmersion.plugin.Plugin
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.pluginhost.DiskLocalFiles
import com.histmersion.pluginhost.SystemProcesses
import com.histmersion.api.plugins.PluginsReport
import com.histmersion.plugin.UpstreamQuota
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Helper, "pending G63 (no free-standing helper objects)")
object Plugins:
  export config.ApiKey as CoreKey

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val Keys: List[ConfigReload.Key] = ConfigReload.Key(PluginHost.Root) :: FirstPartySettings.hostKeys

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def load(
      loaded: LoadedConfig,
      provided: List[Plugin],
      http: () => Plugin.Http,
      quota: HostServices.Quotas,
      previous: Option[Generation] = None,
      changed: List[ConfigReload.Key] = Nil
  ): Generation =
    val (found, errors) = PluginHost.discover(getClass.getClassLoader)
    generation(loaded, found ++ provided, errors, http, quota, previous.fold(Map.empty)(carried(_, changed)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def fetchers(
      loaded: LoadedConfig,
      http: () => Plugin.Http,
      quota: HostServices.Quotas,
      extra: List[Plugin] = Nil
  ): Generation =
    val (found, errors) = PluginHost.discover(getClass.getClassLoader)
    generation(loaded, extra ++ found.filter(p => Fetchers(p.info.id)), errors, http, quota, Map.empty)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def generation(
      loaded: LoadedConfig,
      all: List[Plugin],
      errors: List[Problem],
      http: () => Plugin.Http,
      quota: HostServices.Quotas,
      carry: Map[Plugin.Info.Id, (PluginStatus, Registries)]
  ): Generation =
    val legacy = LegacyPlugins.migrate(loaded.user, loaded.env, defaultKeys(all))
    val (set, setError) = PluginSetResource.load(getClass.getClassLoader) match
      case Right(s) => (s, Nil)
      case Left(e)  => (None, List(e))
    val host = FirstPartySettings.hostView(hostSettings(loaded), legacy.user, legacy.env, all)
    val g = PluginHost.build(
      all,
      legacy.user,
      legacy.env,
      HostServices(http, loaded.env, log, quotaOf(quota), files = new DiskLocalFiles, processes = new SystemProcesses),
      errors ++ legacy.warnings.map(w => Problem.Unclassified(Legacy.Text(w.value))),
      carry,
      fallback = FirstPartySettings.fallback(_, host),
      firstParty = firstParty(set)
    )
    g.modify(_.report.set)
      .setTo(set)
      .modify(_.report.warnings)
      .using(_ ++ setError.map(e => PluginsReport.Warnings(e.sentence)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def hostSettings(loaded: LoadedConfig): org.ekrich.config.Config =
    if !loaded.merged.root.isEmpty then loaded.merged else referenceSettings(loaded.env)

  private def referenceSettings(env: org.ekrich.config.Config): org.ekrich.config.Config =
    AppConfig.loadWithUserFile(env, None).fold(_ => ConfigFactory.empty, _.merged)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def firstParty(set: Option[PluginSet])(id: Plugin.Info.Id): Boolean =
    ReservedNames.firstPartyPlugins(id) && !set.exists(
      _.jars.exists(_.plugins.exists(_.id.value == id.value))
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def defaultKeys(plugins: List[Plugin]): util.plugins.Plugin.Id => Set[SettingsService.ConfigPath] =
    val keys = plugins
      .map(p =>
        p.info.id ->
          PluginHost
            .defaults(p)
            .toOption
            .map(_.root.keySet.asScala.toSet.filterNot(_ == "enabled").map(SettingsService.ConfigPath(_)))
            .getOrElse(Set.empty[SettingsService.ConfigPath])
      )
      .toMap
    id => keys.getOrElse(Plugin.Info.Id(id.value), Set.empty)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def carried(
      previous: Generation,
      changed: List[ConfigReload.Key]
  ): Map[Plugin.Info.Id, (PluginStatus, Registries)] =
    val relevant = changed.filter(k => Keys.exists(HotPlan.keyMatches(k, _)))
    val ids =
      relevant
        .map(pluginId)
        .flatMap(
          _.fold(List(Option.empty[Plugin.Info.Id]))(id =>
            LegacyPlugins.expand(id).map(i => Some(Plugin.Info.Id(i.value)))
          )
        )
    val vaults = previous.contributions.collect { case (id, r) if r.secretVaults.nonEmpty => id }.toSet
    val whole = relevant.exists(k => HotPlan.keyMatches(k, ConfigReload.Key(PluginHost.Root)))
    if ids.flatten.exists(vaults) || (whole && ids.contains(None)) then Map.empty
    else
      val touched = ids.flatten.toSet
      val hostKeys = relevant.filter(k => pluginId(k).isEmpty)
      val peerKeys = relevant.filter(pluginId(_).isDefined)
      previous.report.plugins
        .map(st => Plugin.Info.Id(st.id.value) -> st)
        .filter { (id, st) =>
          !touched(id) && !hostKeys.exists(FirstPartySettings.rebuilds(id, _)) &&
          !peerKeys.exists(k => FirstPartySettings.of(id).exists(_.readsHostKey(k))) &&
          (st.state == PluginState.Disabled.wire ||
            st.state == PluginState.Registered.wire && !previous.withSecrets(id))
        }
        .flatMap((id, _) => previous.carry(id))
        .map(c => Plugin.Info.Id(c._1.id.value) -> c)
        .toMap

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pluginId(key: ConfigReload.Key): Option[util.plugins.Plugin.Id] =
    scala.util.Try(ConfigUtil.splitPath(key.value).asScala.toList).toOption match
      case Some("histmersion" :: "plugins" :: id :: _) if id != PluginHost.OrderKey =>
        util.plugins.Plugin.Id.option(id)
      case _ => None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def coreKey(g: Generation, hostKey: Option[CoreKey]): Option[CoreKey] =
    Option
      .when(g.registered(CorePlugin))(
        g.secret(CorePlugin, PluginHost.ConfigPath("api-key"))
          .fold(hostKey)(v => Option(v.value).map(_.trim).filter(_.nonEmpty).map(CoreKey(_)))
      )
      .flatten

  private val CorePlugin = Plugin.Info.Id("oa-core")

  def offline(provided: List[Plugin]): Generation = offlineWith(provided, Nil, ConfigFactory.empty)

  def offlineWith(
      provided: List[Plugin],
      extra: List[Plugin],
      user: org.ekrich.config.Config,
      env: org.ekrich.config.Config = ConfigFactory.empty,
      carried: Map[Plugin.Info.Id, (PluginStatus, Registries)] = Map.empty
  ): Generation =
    val (found, errors) = PluginHost.discover(getClass.getClassLoader)
    val all = found.filterNot(p => Fetchers(p.info.id) || Offline(p.info.id)) ++ provided ++ extra
    val settings = AppConfig.loadWithUserFile(env, None).fold(_ => ConfigFactory.empty, _.merged)
    val host = FirstPartySettings.hostView(user.withFallback(settings).resolve(), user, env, all)
    PluginHost.build(
      all,
      user,
      env,
      services(
        () =>
          new Plugin.Http {
            @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
            def get(u: Plugin.Http.Url, h: Map[Header.Name, Header.Value]) =
              Left(Problem.Unclassified(Legacy.Text("offline")))
          },
        env
      ),
      errors,
      carried,
      fallback = FirstPartySettings.fallback(_, host),
      firstParty = firstParty(None)
    )

  private val Offline: Set[Plugin.Info.Id] = Set(Plugin.Info.Id("calibre"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val Fetchers: Set[Plugin.Info.Id] =
    Set("archive-org", "oa-unpaywall", "oa-core", "oa-openalex", "oa-landing", "pmc", "arxiv").map(Plugin.Info.Id(_))

  def services(http: () => Plugin.Http, env: org.ekrich.config.Config): HostServices =
    HostServices(http, env, log, files = new DiskLocalFiles, processes = new SystemProcesses)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def quotaOf(quota: HostServices.Quotas): HostServices.Upstream => UpstreamQuota =
    upstream => quota(upstream.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def log(id: HostServices.PluginId, warn: Boolean, message: HostServices.Line): Unit =
    val line = if id.value.isEmpty then s"plugins: $message" else s"plugin $id: $message"
    if warn then scribe.warn(line) else scribe.info(line)
