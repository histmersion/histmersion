package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags

object WrittenCode:
  def apply(tree: Tree)(using Context): Boolean =
    val position = tree.sourcePos
    enclosingInlineds.isEmpty && (position.source eq ctx.compilationUnit.source) && (position.outer eq null)

  def compilerMade(tree: Tree)(using Context): Boolean = tree match
    case definition: MemberDef =>
      val symbol = definition.symbol
      symbol.is(Flags.Synthetic) && !writtenLambda(definition) && !symbol.name.toString.contains("$package")
    case _ => false

  private def writtenLambda(definition: MemberDef)(using Context): Boolean =
    val span = definition.span
    definition.symbol.isAnonymousFunction && span.exists && span.start < span.end

  def traverseInline(tree: Inlined)(traverse: Context ?=> Tree => Unit)(using Context): Unit =
    traverse(tree.call)
    tree.bindings.foreach {
      case definition: ValDef => traverse(definition.rhs)
      case definition: DefDef => traverse(definition.rhs)
      case definition         => traverse(definition)
    }
    traverse(using inlineContext(tree))(tree.expansion)

  def find(tree: Tree)(predicate: Context ?=> Tree => Boolean)(using Context): Option[Tree] =
    var found = Option.empty[Tree]
    val walker = new TreeTraverser:
      def traverse(tree: Tree)(using Context): Unit =
        if found.isEmpty then
          if WrittenCode(tree) && predicate(tree) then found = Some(tree)
          else
            tree match
              case inlined: Inlined => traverseInline(inlined)(traverse)
              case _                => traverseChildren(tree)
    walker.traverse(tree)
    found
