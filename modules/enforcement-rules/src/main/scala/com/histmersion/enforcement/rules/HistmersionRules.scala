package com.histmersion
package enforcement.rules

import dotty.tools.dotc.report
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.plugins.{PluginPhase, StandardPlugin}

final class HistmersionRules extends StandardPlugin:
  val name: String = "histmersion"
  override val description: String = "Histmersion's design rules (rewrite/enforcement.md §3)"

  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    Placement.parse(options) match
      case Right(placement) =>
        val trust =
          if placement.isPart("plugin", "upstream") && placement.configuration == "main" then List(SafeLibraryPhase())
          else Nil
        trust ++ List(RulesPhase(placement), CastPatternPhase())
      case Left(problem) =>
        report.error(s"[E-GRAPH] histmersion-rules: $problem (rewrite/enforcement.md §3)")
        Nil
