package com.histmersion.plugin.testkit

import com.histmersion.util.plugins.guard.PluginLog

/** One line a plugin logged through its context, as the server's log shows it (`<plugin id>: <line>`). */
final case class LogLine(level: PluginLog.Level, text: PluginLog.Text) derives CanEqual
