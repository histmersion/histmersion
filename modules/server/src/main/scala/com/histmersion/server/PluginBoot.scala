package com.histmersion.server

import com.histmersion.config.plugins.{PluginHostConfig, PluginsConfig}
import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.Http
import com.histmersion.util.plugins.{PluginHost, PluginSet, ProviderCalled}
import com.histmersion.util.plugins.guard.{Guarded, PluginLog}
import com.histmersion.util.process.Processes
import com.histmersion.util.runtime.{Graph, Hot, Live, Plan}
import java.time.Clock
import org.ekrich.config.Config
import scribe.Logger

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

  def generation(resolved: Config, previous: PluginSet, rebuild: PluginSet.Rebuild)(using outbound: Http^): PluginSet =
    val guarded = Guarded(settings.callSeconds.period, clock, ProviderCalled.Journal.none)
    val host =
      PluginHost(guarded, PluginLog(_, PluginBoot.Logged), outbound, Processes.launching(settings.bounds), names)
    val set = host.generation(guarded.discover(loader), PluginsConfig.of(resolved, environment), previous, rebuild)
    Logger.root.info(s"plugins: ${set.registered.size.toString} registered of ${set.plugins.size.toString} found")
    set.plugins.foreach(entry =>
      entry.status match
        case PluginSet.Status.Failed(problems) => Logger.root.warn(s"a plugin did not register: ${problems.toString}")
        case PluginSet.Status.Registered | PluginSet.Status.Disabled => ()
    )
    set.notes.foreach(note => Logger.root.warn(s"plugins: ${note.toString}"))
    set

object PluginBoot:
  def name: Plan.Name = Plan.Name("plugins")

  object Logged extends PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit = level match
      case PluginLog.Level.Info => Logger.root.info(s"plugin $text")
      case PluginLog.Level.Warn => Logger.root.warn(s"plugin $text")
