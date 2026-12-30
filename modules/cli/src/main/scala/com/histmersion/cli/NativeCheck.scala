package com.histmersion
package cli

import cli.kernel.{Exit, Shell}
import config.settings.Layers
import util.console.Console
import util.runtime.Startup

object NativeCheck:
  def run(reference: String, loader: ClassLoader)(using console: Console): Exit =
    Layers.of(reference, Layers.UserFile.none, Map.empty) match
      case Right(_) if reference.nonEmpty && Startup.timeZones.isRight && PluginProjects.templatesBundled(loader) =>
        console.line("JDK tzdb, reference.conf, plugin templates and main-thread config checked")
        Shell.selfCheck
      case _ =>
        console.problem("native self-check failed: JDK tzdb, reference.conf or plugin templates")
        Exit.Fault
