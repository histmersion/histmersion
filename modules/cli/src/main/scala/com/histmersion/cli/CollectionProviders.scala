package com.histmersion
package cli

import config.plugins.{PluginHostConfig, PluginsConfig}
import domain.kernel.entity.IdSource
import plugin.api.Registry
import util.http.{Http, HttpProblem}
import util.nonempty.NonEmptyVector
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{CollectionCall, Guarded, PluginLog}
import util.process.Processes

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import org.ekrich.config.Config

import java.time.Clock

final class CollectionProviders private (val generation: PluginSet, guarded: Guarded):
  def names: Vector[Registry.Id] = generation.collections.map(_.id).sortBy(_.plain)

  def collection(name: Registry.Id): Option[CollectionCall] =
    generation.collections.find(_.id == name).map(guarded.collection)

object CollectionProviders:
  def configured(
      root: Config,
      environment: Map[String, String],
      loader: ClassLoader,
      clock: Clock,
      logs: PluginLog.Sink,
      names: IdSource,
      journal: ProviderCalled.Journal = ProviderCalled.Journal.none
  ): Either[ConfigDecodingError, CollectionProviders] =
    PluginHostConfig.settings(root).map { settings =>
      registered(root, environment, loader, clock, logs, journal, settings, Processes.launching(settings.bounds), names)
    }

  def withLauncher(
      root: Config,
      environment: Map[String, String],
      loader: ClassLoader,
      clock: Clock,
      logs: PluginLog.Sink,
      journal: ProviderCalled.Journal,
      launcher: Processes^,
      names: IdSource
  ): Either[ConfigDecodingError, CollectionProviders] =
    PluginHostConfig
      .settings(root)
      .map(settings => registered(root, environment, loader, clock, logs, journal, settings, launcher, names))

  private def registered(
      root: Config,
      environment: Map[String, String],
      loader: ClassLoader,
      clock: Clock,
      logs: PluginLog.Sink,
      journal: ProviderCalled.Journal,
      settings: PluginHostConfig,
      launcher: Processes^,
      names: IdSource
  ): CollectionProviders =
    val guarded = Guarded(settings.callSeconds.period, clock, journal)
    val outbound = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))
    val host = PluginHost(guarded, PluginLog(_, logs), outbound, launcher, names)
    val generation = host.generation(
      guarded.discover(loader),
      PluginsConfig.of(root, environment),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    CollectionProviders(generation, guarded)
