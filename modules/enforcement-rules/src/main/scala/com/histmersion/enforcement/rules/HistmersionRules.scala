package com.histmersion.enforcement.rules

import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.plugins.{PluginPhase, StandardPlugin}
import dotty.tools.dotc.report

final class HistmersionRules extends StandardPlugin:
  val name: String = "histmersion"
  override val description: String = "Histmersion's design rules (rewrite/enforcement.md §3)"

  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    Placement.parse(options) match
      case Right(placement) => List(RulesPhase(placement), CastPatternPhase())
      case Left(problem)    =>
        report.error(s"[E-GRAPH] histmersion-rules: $problem (rewrite/enforcement.md §3)")
        Nil
