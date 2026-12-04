package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.report

object InitRules:
  def check(valDef: ValDef)(using Context): Unit =
    val symbol = valDef.symbol
    val owner = symbol.owner
    if owner.is(Flags.ModuleClass) && owner.owner.is(Flags.Package) && !symbol.is(Flags.Synthetic) &&
      !symbol.is(Flags.Module) && !symbol.is(Flags.Given) && !symbol.is(Flags.ParamAccessor) &&
      !symbol.isAllOf(Flags.EnumValue) &&
      !valDef.rhs.isEmpty && !pure(valDef.rhs)
    then
      report.error(
        Rule.Init.message(
          s"${symbol.name.toString} runs code when ${owner.name.toString.stripSuffix("$")} is first touched: build it in the composition, or make it a def"
        ),
        valDef.srcPos
      )

  private def pure(tree: Tree)(using Context): Boolean = tree match
    case Literal(_)                   => true
    case Typed(inner, _)              => pure(inner)
    case Inlined(_, Nil, inner)       => pure(inner)
    case Block(Nil, inner)            => pure(inner)
    case Block((_: DefDef) :: Nil, _) => true
    case _: Closure                   => true
    case New(_)                       => true
    case Ident(_) | Select(_, _)      =>
      tree.symbol.is(Flags.Module) || tree.symbol.is(Flags.Enum) || tree.symbol.isStatic && tree.symbol.isStableMember
    case TypeApply(inner, _)        => pure(inner)
    case Apply(function, arguments) => constructs(function) && arguments.forall(pure)
    case SeqLiteral(elements, _)    => elements.forall(pure)
    case _                          => false

  private def constructs(function: Tree)(using Context): Boolean =
    val symbol = function.symbol
    symbol.isConstructor ||
    symbol.name.toString == "apply" && symbol.owner.is(Flags.ModuleClass) &&
    symbol.owner.companionClass.is(Flags.CaseClass)
