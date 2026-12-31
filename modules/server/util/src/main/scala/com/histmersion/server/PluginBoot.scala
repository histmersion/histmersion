package com.histmersion
package server

import config.plugins.{PluginHostConfig, PluginsConfig}
import config.settings.Layers
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.http.Http
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{GrantedProcesses, Guarded, PluginLog}
import util.process.Processes
import util.runtime.{Graph, Hot, Live, Plan}

import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config
import scribe.Logger

import java.time.Clock

final class PluginBoot(
    loader: ClassLoader,
    settings: PluginHostConfig,
    environment: Map[String, String],
    clock: Clock,
    names: IdSource
):
  def node(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[PluginSet]] =
    graph
      .node[PluginSet](PluginBoot.name, Vector.empty, PluginsConfig.keys)(building =>
        lent ?=>
          Right(
            generation(
              building.config.resolved,
              building.previous.getOrElse(PluginSet.empty),
              building.previous.fold(PluginSet.Rebuild.Everything)(_ => PluginsConfig.rebuild(building.changed))
            )(using lent)
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def discovered: Guarded.Discovered = guard.discover(loader)

  def generation(resolved: Config, previous: PluginSet, rebuild: PluginSet.Rebuild)(using outbound: Http^): PluginSet =
    generation(discovered, resolved, previous, rebuild)

  def generation(found: Guarded.Discovered, resolved: Config, previous: PluginSet, rebuild: PluginSet.Rebuild)(using
      outbound: Http^
  ): PluginSet =
    val guarded = guard
    val host =
      PluginHost(
        guarded,
        PluginLog(_, PluginBoot.Logged),
        outbound,
        Processes.launching(settings.bounds),
        names,
        launches = settings.launches.map(_.transformInto[GrantedProcesses.Bounds])
      )
    val set = host.generation(found, PluginsConfig.of(resolved, environment), previous, rebuild)
    Logger.root.info(s"plugins: ${set.registered.size.toString} registered of ${set.plugins.size.toString} found")
    set.plugins.foreach(entry =>
      entry.status match
        case PluginSet.Status.Failed(problems) => Logger.root.warn(s"a plugin did not register: ${problems.toString}")
        case PluginSet.Status.Registered | PluginSet.Status.Disabled => ()
    )
    set.notes.foreach(note => Logger.root.warn(s"plugins: ${note.toString}"))
    set

  private def guard: Guarded = Guarded(settings.callSeconds.period, clock, ProviderCalled.Journal.none)

object PluginBoot:
  def name: Plan.Name = Plan.Name("plugins")

  object Logged extends PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit = level match
      case PluginLog.Level.Info => Logger.root.info(s"plugin $text")
      case PluginLog.Level.Warn => Logger.root.warn(s"plugin $text")
