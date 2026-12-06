package safety.castplugin

import com.histmersion.enforcement.rules.WrittenCode
import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.plugins.{PluginPhase, StandardPlugin}
import dotty.tools.dotc.report
import dotty.tools.dotc.transform.{PatternMatcher, Pickler, Staging, TypeTestsCasts}

class CastPlugin extends StandardPlugin:
  val name = "safety-cast"
  val description = "Written cast experiment"
  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    List(new CastPhase, new PatternPhase)

class CastPhase extends PluginPhase:
  val phaseName = "safety-cast"
  override val runsAfter = Set(Pickler.name)
  override val runsBefore = Set(Staging.name)

  override def transformUnit(tree: Tree)(using Context): Tree =
    val walker = new TreeTraverser:
      private var synthetic = 0
      def traverse(tree: Tree)(using Context): Unit =
        val entered = tree match
          case definition: MemberDef =>
            definition.symbol.is(Flags.Synthetic) && !definition.symbol.name.toString.contains("$package")
          case _ => false
        if entered then synthetic += 1
        try
          if synthetic == 0 && WrittenCode(tree) then
            tree match
              case application: TypeApply
                  if application.fun.symbol == ctx.definitions.Any_asInstanceOf ||
                    application.fun.symbol == ctx.definitions.Any_isInstanceOf =>
                report.error("[E-CAST] written cast or type test", tree.srcPos)
              case _ => ()
          tree match
            case inlined: Inlined => WrittenCode.traverseInline(inlined)(traverse)
            case _                => traverseChildren(tree)
        finally if entered then synthetic -= 1
    walker.traverse(tree)
    tree

class PatternPhase extends PluginPhase:
  val phaseName = "safety-pattern"
  override val runsAfter = Set(PatternMatcher.name)
  override val runsBefore = Set("erasure")

  override def transformUnit(tree: Tree)(using Context): Tree =
    val walker = new TreeTraverser:
      def traverse(tree: Tree)(using Context): Unit =
        if WrittenCode(tree) then
          tree match
            case application @ TypeApply(Select(expr, _), target :: Nil)
                if application.fun.symbol == ctx.definitions.Any_typeTest =>
              val trusted = application.hasAttachment(PatternMatcher.TrustedTypeTestKey)
              val reason = TypeTestsCasts.whyUncheckable(expr.tpe.widen, target.tpe, tree.span, trusted)
              if reason.nonEmpty then report.error("[E-CAST] unchecked pattern: " + reason, tree.srcPos)
            case _ => ()
        tree match
          case inlined: Inlined => WrittenCode.traverseInline(inlined)(traverse)
          case _                => traverseChildren(tree)
    walker.traverse(tree)
    tree
