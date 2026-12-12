package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Constants
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.core.NameKinds
import dotty.tools.dotc.core.Types.Type
import dotty.tools.dotc.report

object ArgumentRules:
  private val namedBefore = """([A-Za-z_][A-Za-z0-9_]*)\s*=\s*$""".r.unanchored

  def check(apply: Apply)(using Context): Unit =
    val method = apply.fun.symbol
    if method.exists && method.is(Flags.Method) && !method.is(Flags.JavaDefined) &&
      Names.qualified(method).startsWith("com.histmersion.") && !apply.span.isSynthetic
    then
      val parameters = method.paramSymss.filter(_.forall(_.isTerm)).find(_.size == apply.args.size).getOrElse(Nil)
      if parameters.size == apply.args.size && parameters.nonEmpty then
        val types: List[Type] = parameters.map(_.info.widenDealias)
        apply.args.zip(parameters).zipWithIndex.foreach { case ((argument, parameter), index) =>
          val parameterType = types(index)
          val shared = types.zipWithIndex.exists((other, at) => at != index && other =:= parameterType)
          val booleanLiteral = argument match
            case Literal(constant) => constant.tag == Constants.BooleanTag
            case _                 => false
          if (shared || booleanLiteral) && !argument.span.isSynthetic && !defaulted(argument) &&
            !named(argument, parameter.name.toString)
          then
            report.error(
              Rule.Arg.message(
                s"pass ${parameter.name.toString} by name: ${
                    if booleanLiteral then "a Boolean literal" else "it shares its type with another parameter"
                  } of ${method.name.toString}"
              ),
              argument.srcPos
            )
        }

  private def defaulted(argument: Tree)(using Context): Boolean =
    val symbol = argument.symbol
    symbol.exists && symbol.name.is(NameKinds.DefaultGetterName)

  private def named(argument: Tree, parameter: String)(using Context): Boolean =
    val source = ctx.compilationUnit.source
    val start = argument.span.start
    val from = math.max(0, start - 120)
    val text = source.textContent
    val before = text.substring(from, start)
    val at = text.substring(start, math.min(text.length, argument.span.end))
    val namedAt = at.matches(s"(?s)${java.util.regex.Pattern.quote(parameter)}\\s*=[^=>].*")
    namedAt || (before match
      case namedBefore(name) => name == parameter
      case _                 => false)
