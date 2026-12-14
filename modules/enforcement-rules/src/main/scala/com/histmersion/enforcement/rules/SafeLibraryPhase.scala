package com.histmersion
package enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Annotations.Annotation
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Flags.ModuleVal
import dotty.tools.dotc.core.Symbols.*
import dotty.tools.dotc.plugins.PluginPhase
import dotty.tools.dotc.util.Spans.NoSpan

final class SafeLibraryPhase extends PluginPhase:
  val phaseName: String = "histmersion-safe-libraries"
  override val runsAfter: Set[String] = Set("typer")
  override val runsBefore: Set[String] = Set("posttyper")

  override def transformUnit(tree: Tree)(using Context): Tree =
    SafeLibraryPhase.modules.foreach { name =>
      val symbol = getModuleIfDefined(name)
      if symbol.exists then
        val cls = if symbol.is(ModuleVal) then symbol.moduleClass else symbol
        if !cls.hasAnnotation(defn.AssumeSafeAnnot) then cls.addAnnotation(Annotation(defn.AssumeSafeAnnot, NoSpan))
    }
    tree

object SafeLibraryPhase:
  private val modules = List(
    "hearth.kindlings.parser.Grammar",
    "hearth.kindlings.parser.ParserEngine",
    "io.scalaland.chimney.dsl.dsl$package",
    "io.scalaland.chimney.dsl.TransformerConfiguration"
  )
