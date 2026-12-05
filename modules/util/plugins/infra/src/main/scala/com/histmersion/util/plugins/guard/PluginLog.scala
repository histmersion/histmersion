package com.histmersion.util.plugins.guard

import com.histmersion.kernel.Newtype
import com.histmersion.plugin.api.{Log, Plugin}
import io.github.iltotore.iron.constraint.any.Pure

final class PluginLog(plugin: Plugin.Info.Id, sink: PluginLog.Sink) extends Log:
  def info(line: Log.Line): Unit =
    sink.written(PluginLog.Level.Info, PluginLog.Text.of(s"${plugin.plain}: ${line.plain}"))
  def warn(line: Log.Line): Unit =
    sink.written(PluginLog.Level.Warn, PluginLog.Text.of(s"${plugin.plain}: ${line.plain}"))

object PluginLog:
  trait Sink:
    def written(level: Level, text: Text): Unit

  enum Level derives CanEqual:
    case Info, Warn

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[guard] def of(text: String): Text = carry(text)
