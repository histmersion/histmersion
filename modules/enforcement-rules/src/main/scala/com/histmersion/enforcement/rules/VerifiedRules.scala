package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.core.Symbols.*
import dotty.tools.dotc.core.Types.Type
import dotty.tools.dotc.report
import dotty.tools.dotc.util.SrcPos

final class VerifiedRules:
  private val ensuring = "stainless.lang.StaticChecks.Ensuring.ensuring"
  private val require = "stainless.lang.StaticChecks.require"
  private val specifications = Set(
    ensuring,
    require,
    "stainless.lang.StaticChecks.assert",
    "stainless.lang.ghost",
    "stainless.lang.decreases"
  )
  private val specificationOnly = Set("stainless.lang.forall", "stainless.lang.old", "stainless.lang.snapshot")
  private val ghost = "stainless.annotation.ghost"
  private val standardContainers = Set("scala.Option", "scala.Some", "scala.None")

  final private case class Scope(specification: Boolean, publicFunction: Boolean):
    def inSpecification: Scope = Scope(specification = true, publicFunction = publicFunction)

  def check(tree: Tree)(using Context): Unit =
    Walker(Scope(specification = false, publicFunction = false)).traverse(tree)

  private def error(text: String, position: SrcPos)(using Context): Unit =
    report.error(Rule.Verified.message(text), position)

  final private class Walker(scope: Scope) extends TreeTraverser:
    def traverse(tree: Tree)(using Context): Unit = tree match
      case inlined: Inlined                                    => WrittenCode.traverseInline(inlined)(traverse)
      case _ if !WrittenCode(tree)                             => traverseChildren(tree)
      case defDef: DefDef if defDef.symbol.isAnonymousFunction => traverseChildren(tree)
      case defDef: DefDef if defDef.symbol.is(Flags.Synthetic) => ()
      case defDef: DefDef                                      => function(defDef, scope)
      case definition: MemberDef if definition.symbol.is(Flags.Synthetic) => ()
      case apply: Apply if named(apply.fun) == ensuring                   =>
        error(
          "an ensuring that is not the whole body of a function weakens its contract: write { body }.ensuring(…)",
          apply.srcPos
        )
        specification(apply, scope)
      case apply: Apply if specifications.contains(named(apply.fun)) =>
        if named(apply.fun) == require && scope.publicFunction then
          error(
            "a public function takes no require: callers outside the proof cannot meet it; refine the parameters' types",
            apply.srcPos
          )
        specification(apply, scope)
      case _ =>
        inspect(tree, scope)
        traverseChildren(tree)

  private def specification(apply: Apply, scope: Scope)(using Context): Unit =
    Walker(scope).traverse(apply.fun)
    apply.args.foreach(Walker(scope.inSpecification).traverse)

  private def function(defDef: DefDef, scope: Scope)(using Context): Unit =
    val symbol = defDef.symbol
    val ghostBody = symbol.annotations.exists(annotation => Names.qualified(annotation.symbol) == ghost)
    val public = symbol.owner.isClass && isPublic(symbol) && !symbol.isConstructor && !symbol.is(Flags.Deferred) &&
      !ghostBody
    val inner = Scope(specification = scope.specification || ghostBody, publicFunction = public)
    defDef.paramss.foreach(_.foreach(Walker(inner).traverse))
    Walker(inner).traverse(defDef.tpt)
    topEnsuring(defDef.rhs) match
      case Some(contract) =>
        val receiver = ensured(contract)
        if !braced(receiver) then
          error(
            s"${symbol.name.toString}'s body spans lines without braces: write { body }.ensuring(…), so the formatter cannot attach the contract to the last line alone",
            receiver.srcPos
          )
        Walker(inner).traverse(receiver)
        contract.args.foreach(Walker(inner.inSpecification).traverse)
      case None =>
        if public && !defDef.rhs.isEmpty then
          error(
            s"the public function ${symbol.name.toString} states no postcondition: write { body }.ensuring(…)",
            defDef.srcPos
          )
        Walker(inner).traverse(defDef.rhs)

  private def topEnsuring(rhs: Tree)(using Context): Option[Apply] = rhs match
    case apply: Apply if named(apply.fun) == ensuring => Some(apply)
    case Inlined(_, Nil, expansion)                   => topEnsuring(expansion)
    case _                                            => None

  private def ensured(contract: Apply): Tree = contract.fun match
    case Select(Apply(_, receiver :: Nil), _) => receiver
    case Select(qualifier, _)                 => qualifier
    case other                                => other

  private def braced(receiver: Tree)(using Context): Boolean =
    val span = receiver.span
    if !span.exists then true
    else
      val text = ctx.source.textContent
      val singleLine = !text.slice(span.start, span.end).contains('\n')
      singleLine || text(span.start) == '{' || previousVisible(text, span.start).contains('{')

  private def previousVisible(text: String, before: Int): Option[Char] =
    text.slice(0, before).reverseIterator.find(character => !character.isWhitespace)

  private def inspect(tree: Tree, scope: Scope)(using Context): Unit =
    if !tree.span.isSynthetic then
      tree match
        case _: Ident | _: Select =>
          val symbol = tree.symbol
          if symbol.exists then
            val name = Names.qualified(symbol)
            if !scope.specification && specificationOnly.contains(name) then
              error(
                s"$name is a specification: use it only inside require, assert, ensuring, ghost or decreases",
                tree.srcPos
              )
            if !scope.specification && symbol.is(Flags.Method) &&
              symbol.annotations.exists(annotation => Names.qualified(annotation.symbol) == ghost)
            then error(s"${symbol.name.toString} is a ghost function: call it only from a specification", tree.srcPos)
            if standardLibrary(name) then
              error(s"$name is the standard library's: a verified part uses stainless.lang's types", tree.srcPos)
        case typeTree: TypeTree if typeTree.span.exists && typeTree.span.start < typeTree.span.end =>
          if mentionsStandardLibrary(typeTree.tpe) then
            error(
              s"${typeTree.tpe.show} names the standard library's Option or collections: a verified part uses stainless.lang's types",
              tree.srcPos
            )
        case _ => ()

  private def mentionsStandardLibrary(tpe: Type)(using Context): Boolean =
    tpe.existsPart { part =>
      val symbol = part.typeSymbol
      symbol.exists && symbol.isClass && standardLibrary(Names.qualified(symbol))
    }

  private def standardLibrary(name: String): Boolean =
    standardContainers.contains(name) || Names.isPrefixOf("scala.collection", name)

  private def named(tree: Tree)(using Context): String =
    val symbol = tree.symbol
    if symbol.exists then Names.qualified(symbol) else ""

  private def isPublic(symbol: Symbol)(using Context): Boolean =
    !symbol.is(Flags.Private) && !symbol.is(Flags.Protected) && !symbol.privateWithin.exists
