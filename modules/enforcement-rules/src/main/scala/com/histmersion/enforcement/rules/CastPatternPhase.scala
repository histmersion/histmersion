package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.Tree
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.plugins.PluginPhase
import dotty.tools.dotc.transform.PatternMatcher

final class CastPatternPhase extends PluginPhase:
  val phaseName: String = "histmersion-cast-patterns"
  override val runsAfter: Set[String] = Set(PatternMatcher.name)
  override val runsBefore: Set[String] = Set("erasure")

  override def transformUnit(tree: Tree)(using Context): Tree =
    CastRules.patterns(tree)
    tree
