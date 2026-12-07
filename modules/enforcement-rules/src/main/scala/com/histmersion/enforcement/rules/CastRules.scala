package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.report
import dotty.tools.dotc.transform.{PatternMatcher, TypeTestsCasts}

object CastRules:
  def calls(tree: Tree)(using Context): Unit = check(tree, patterns = false)

  def patterns(tree: Tree)(using Context): Unit = check(tree, patterns = true)

  private def check(tree: Tree, patterns: Boolean)(using Context): Unit =
    var reported = Set.empty[(Int, Int)]
    val walker = new TreeTraverser:
      private var synthetic: Int = 0

      private def refuse(tree: Tree, reason: String)(using Context): Unit =
        val position = (tree.span.start, tree.span.end)
        if !reported.contains(position) then
          reported += position
          report.error(Rule.Cast.message(reason), tree.srcPos)

      private def catchPattern(tree: Tree)(using Context): Unit =
        if WrittenCode(tree) then
          tree match
            case Bind(_, pattern) => catchPattern(pattern)
            case Typed(_, target) =>
              val reason = TypeTestsCasts.whyUncheckable(ctx.definitions.ThrowableType, target.tpe, tree.span, false)
              if reason.nonEmpty then refuse(tree, s"an unchecked catch pattern: $reason")
            case _ => ()

      def traverse(tree: Tree)(using Context): Unit =
        val entered = tree match
          case definition: MemberDef =>
            definition.symbol.is(Flags.Synthetic) && !definition.symbol.name.toString.contains("$package")
          case _ => false
        if entered then synthetic += 1
        try
          if (patterns || synthetic == 0) && WrittenCode(tree) then
            tree match
              case Try(_, cases, _) if patterns => cases.foreach(caseDef => catchPattern(caseDef.pat))
              case application: TypeApply
                  if !patterns && (application.fun.symbol == ctx.definitions.Any_asInstanceOf ||
                    application.fun.symbol == ctx.definitions.Any_isInstanceOf) =>
                refuse(tree, "a written cast or type test: use a checked pattern or a typed API")
              case application @ TypeApply(Select(expr, _), target :: Nil)
                  if patterns && application.fun.symbol == ctx.definitions.Any_typeTest =>
                val trusted = application.hasAttachment(PatternMatcher.TrustedTypeTestKey)
                val reason = TypeTestsCasts.whyUncheckable(expr.tpe.widen, target.tpe, tree.span, trusted)
                if reason.nonEmpty then refuse(tree, s"an unchecked type pattern: $reason")
              case _ => ()
          tree match
            case inlined: Inlined => WrittenCode.traverseInline(inlined)(traverse)
            case _                => traverseChildren(tree)
        finally if entered then synthetic -= 1
    walker.traverse(tree)
