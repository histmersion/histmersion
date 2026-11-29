package com.histmersion
package server

import com.histmersion.config.{AppConfig, LoadedConfig}
import com.histmersion.api.plugins.PluginStatus
import com.histmersion.plugin.Plugin
import com.histmersion.pluginhost.{Generation, HostServices, HttpTransport, PolicyHttp, Registries}
import com.histmersion.domain.library.acquisition.{CoreBudget, HttpPlugin, SttpHttp}
import com.histmersion.server.agents.BuiltinAi
import com.histmersion.util.plugins.Plugins
import org.ekrich.config.ConfigFactory
import com.histmersion.config.ConfigReload
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Server)
object ServerPlugins:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def load(
      loaded: LoadedConfig,
      previous: Option[Generation] = None,
      changed: List[ConfigReload.Key] = Nil,
      core: CoreBudget,
      transport: AppConfig => HttpTransport = PolicyHttp.acquisitionTransport
  ): Generation =
    lazy val http = new SttpHttp(PolicyHttp.acquisition(loaded.config, transport(loaded.config)))
    Plugins.load(loaded, providers, () => HttpPlugin(http), quotas(loaded, core), previous, changed)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def fetchers(
      loaded: LoadedConfig,
      http: () => Plugin.Http,
      core: CoreBudget,
      extra: List[Plugin] = Nil
  ): Generation =
    Plugins.fetchers(loaded, http, quotas(loaded, core), extra)

  def offline: Generation = Plugins.offline(providers)

  def offlineWith(
      extra: List[Plugin],
      user: org.ekrich.config.Config,
      env: org.ekrich.config.Config = ConfigFactory.empty,
      carried: Map[Plugin.Info.Id, (PluginStatus, Registries)] = Map.empty
  ): Generation =
    Plugins.offlineWith(providers, extra, user, env, carried)

  def providers: List[Plugin] = BuiltinAi.plugins

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def quotas(loaded: LoadedConfig, core: CoreBudget): HostServices.Quotas =
    CoreBudget.quotas(core, CoreBudget.limits(loaded.config.acquire.core))
