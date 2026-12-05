package com.histmersion.server

import com.histmersion.config.plugins.{PluginHostConfig, PluginsConfig}
import com.histmersion.util.http.Http
import com.histmersion.util.plugins.{PluginHost, PluginSet, ProviderCalled}
import com.histmersion.util.plugins.guard.{Guarded, PluginLog}
import com.histmersion.util.process.Processes
import java.time.Clock
import org.ekrich.config.Config
import scribe.Logger

final class PluginBoot(loader: ClassLoader, settings: PluginHostConfig, clock: Clock):
  def generation(resolved: Config, environment: Map[String, String])(using outbound: Http): PluginSet =
    val guarded = Guarded(settings.callSeconds.period, clock, ProviderCalled.Journal.none)
    val host = PluginHost(guarded, PluginLog(_, PluginBoot.Logged), outbound, Processes.launching(Map.empty))
    val set = host.generation(
      guarded.discover(loader),
      PluginsConfig.of(resolved, environment),
      PluginSet.empty,
      PluginHost.Rebuild.Everything
    )
    Logger.root.info(s"plugins: ${set.registered.size.toString} registered of ${set.plugins.size.toString} found")
    set.plugins.foreach(entry =>
      entry.status match
        case PluginSet.Status.Failed(problems) => Logger.root.warn(s"a plugin did not register: ${problems.toString}")
        case PluginSet.Status.Registered | PluginSet.Status.Disabled => ()
    )
    set.notes.foreach(note => Logger.root.warn(s"plugins: ${note.toString}"))
    set

object PluginBoot:
  object Logged extends PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit = level match
      case PluginLog.Level.Info => Logger.root.info(s"plugin $text")
      case PluginLog.Level.Warn => Logger.root.warn(s"plugin $text")
