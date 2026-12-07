package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.plugins.PluginPhase
import dotty.tools.dotc.transform.{Pickler, Staging}

final class RulesPhase(placement: Placement) extends PluginPhase:
  val phaseName: String = "histmersion-rules"
  override val runsAfter: Set[String] = Set(Pickler.name)
  override val runsBefore: Set[String] = Set(Staging.name)

  override def transformUnit(tree: Tree)(using Context): Tree =
    val source = ctx.compilationUnit.source
    val testSources = source.file.path.contains("/src/test/")
    SourceRules(placement).check(source)
    CastRules.calls(tree)
    TypedRules(placement, testSources, entryPoint = declaresMain(tree)).check(tree)
    if placement.isPart("verified") && !testSources then VerifiedRules().check(tree)
    tree

  private def declaresMain(tree: Tree)(using Context): Boolean =
    WrittenCode
      .find(tree) {
        case defDef: DefDef => defDef.symbol.annotations.exists(a => Names.qualified(a.symbol) == "scala.main")
        case _              => false
      }
      .isDefined
