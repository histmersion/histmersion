package com.histmersion
package enforcement.rules

import dotty.tools.dotc.report
import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Symbols.{defn, ClassSymbol, Symbol}
import dotty.tools.dotc.core.Types.Type
import dotty.tools.dotc.util.SrcPos

final class KernelRules(placement: Placement, testSources: Boolean):
  private val headNames = Set(
    "scala.collection.IterableOps.head",
    "scala.collection.IterableLike.head",
    "scala.collection.LinearSeqOps.head",
    "scala.collection.IndexedSeqOps.head",
    "scala.collection.immutable.List.head",
    "scala.collection.immutable.Vector.head",
    "scala.collection.immutable.::.head"
  )
  private val messageNames = Set("java.lang.Throwable.getMessage", "java.lang.Throwable.getLocalizedMessage")
  private val nnNames =
    Set(
      "scala.Predef.nn",
      "scala.runtime.stdLibPatches.Predef.nn",
      "scala.runtime.Scala3RunTime.nn",
      "scala.runtime.Scala3RunTime.nnFail"
    )
  private val schemaNames = Set("sttp.tapir.Schema.apply", "sttp.tapir.Schema.<init>")
  private val problemTrait = "com.histmersion.domain.kernel.problem.Problem"
  private val outsideTextProblems =
    Set("com.histmersion.domain.kernel.problem.Fault", "com.histmersion.domain.kernel.problem.Unrecognised")
  private val wording = "com.histmersion.api.kernel.Wording"
  private val readTransaction = "com.histmersion.domain.kernel.database.ReadTx"

  private def error(rule: Rule, text: String, position: SrcPos)(using Context): Unit =
    report.error(rule.message(text), position)

  private def kernelOrBoundary: Boolean =
    placement.isPart("boundary") || placement.roots.exists(Names.isPrefixOf("com.histmersion.kernel", _))

  private val mapFacade = "com.histmersion.web.kernel.map"

  private def nullsAllowed(enclosingPackage: String): Boolean =
    placement.isPart("boundary", "tool") || (placement.area.startsWith("util.") && placement.isPart("infra")) ||
      (placement.inArea("web-kernel") && enclosingPackage == mapFacade)

  def reference(name: String, enclosingPackage: String, position: SrcPos)(using Context): Unit =
    if headNames.contains(name) && !testSources && !placement.inArea("nonempty") then
      error(
        Rule.NonEmpty,
        s"$name takes the first element of a collection that may be empty: keep a NonEmptyVector, or headOption",
        position
      )
    if messageNames.contains(name) && !testSources && !kernelOrBoundary then
      error(Rule.External, s"$name shows outside text: a Fault is built only by the kernel's Faults", position)
    if nnNames.contains(name) && !nullsAllowed(enclosingPackage) then
      error(
        Rule.Null,
        s"`.nn` handles a Java null: only a boundary, a util infra part or the map facade ($mapFacade) meets one",
        position
      )

  def nullLiteral(enclosingPackage: String, position: SrcPos)(using Context): Unit =
    if !nullsAllowed(enclosingPackage) && !testSources then
      error(
        Rule.Null,
        s"a null literal: absence is an Option; only a boundary, a util infra part or the map facade ($mapFacade) meets a null",
        position
      )

  def given_(symbol: Symbol, result: Type, position: SrcPos)(using Context): Unit =
    if symbol.is(Flags.Given) && Names.qualified(result.widenDealias.typeSymbol).endsWith(".JsoniterConfig") &&
      !placement.inArea("boundary-json")
    then error(Rule.Schema, "a second JsoniterConfig: codecs and schemas share the one in boundary-json", position)

  def classDefinition(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    if !testSources then
      smartConstructor(cls, position)
      problemFields(cls, position)
      vocabulary(cls, position)
      transactionMinted(cls, position)

  private def transactionMinted(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    if !cls.is(Flags.Trait) && !placement.inArea("util.database") &&
      cls.baseClasses.exists(base => Names.qualified(base) == readTransaction)
    then
      error(
        Rule.Transaction,
        s"${cls.name.toString} implements a transaction: only util.database mints ReadTx and WriteTx, inside Transactor",
        position
      )

  private def smartConstructor(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    if cls.is(Flags.CaseClass) && !cls.is(Flags.ModuleClass) then
      val companion = cls.companionModule
      val smart = companion.exists &&
        List("from", "parse").exists { name =>
          companion.info.decl(dotty.tools.dotc.core.Names.termName(name)).alternatives.exists { member =>
            Names.qualified(member.info.finalResultType.widenDealias.typeSymbol) == "scala.util.Either"
          }
        }
      val constructor = cls.primaryConstructor
      if smart && !constructor.is(Flags.Private) && !constructor.privateWithin.exists then
        error(
          Rule.Smart,
          s"${cls.name.toString} has a smart constructor but a public one too: make the constructor private",
          position
        )

  private def problemFields(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    val cases = if cls.is(Flags.Enum) then cls.children.filter(_.isClass) else Nil
    if cls.baseClasses.exists(base => base != cls && Names.qualified(base) == problemTrait) then
      (cls :: cases).flatMap(_.primaryConstructor.paramSymss.flatten.filter(_.isTerm)).foreach { parameter =>
        val field = parameter.info.widenDealias.typeSymbol
        if Names.qualified(field) == "java.lang.String" || field.derivesFrom(defn.ThrowableClass) then
          error(
            Rule.Problem,
            s"${parameter.owner.owner.name.toString}.${parameter.name.toString} carries free text: a problem's fields are newtypes and enums",
            position
          )
      }

  private def vocabulary(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    if cls.is(Flags.ModuleClass) && !cls.companionClass.exists then
      val members = cls.info.decls.toList.filter(member =>
        member.isTerm && !member.isConstructor && !member.is(Flags.Synthetic) && !member.is(Flags.Module)
      )
      val constants = members.filter(member =>
        !member.is(Flags.Method) && Names.qualified(member.info.widenDealias.typeSymbol) == "java.lang.String"
      )
      if members.size >= 2 && constants.size == members.size then
        error(
          Rule.Vocab,
          s"object ${cls.name.toString} holds only string constants: a closed set of words is an enum with wire strings",
          position
        )

  def call(apply: Apply)(using Context): Unit =
    val method = Names.qualified(apply.fun.symbol)
    if schemaNames.contains(method) && !testSources then
      error(Rule.Schema, "a Schema built by hand: request KindlingsSchema in a derives clause", apply.srcPos)
    outsideTextProblem(apply)
    interpolation(method, apply)

  private def outsideTextProblem(apply: Apply)(using Context): Unit =
    val method = apply.fun.symbol
    val builds = method.isConstructor || method.name.toString == "apply"
    val built = Names.qualified(method.owner)
    val ownFile = method.owner.source eq summon[Context].compilationUnit.source
    if builds && outsideTextProblems.contains(built) && !ownFile && !testSources && !kernelOrBoundary then
      error(
        Rule.Problem,
        s"$built carries outside text: only the kernel's Faults and the stored-entry reader build one",
        apply.srcPos
      )

  private def interpolation(method: String, apply: Apply)(using Context): Unit =
    if method == "scala.StringContext.s" then
      apply.args.flatMap(spliced).foreach { argument =>
        val kind = argument.tpe.widenDealias.typeSymbol
        if (kind.is(Flags.Enum) || kind.isAllOf(Flags.EnumCase)) && Names.qualified(kind).startsWith("com.histmersion.")
        then
          error(
            Rule.Vocab,
            s"${kind.name.toString} is spliced into text as its toString: render its wire string or its label",
            argument.srcPos
          )
      }

  private def spliced(tree: Tree): List[Tree] = tree match
    case Typed(inner, _)         => spliced(inner)
    case SeqLiteral(elements, _) => elements
    case other                   => List(other)

  def branch(condition: Tree)(using Context): Unit =
    if !testSources then
      WrittenCode
        .find(condition)(tree => tree.symbol.exists && producesText(tree.symbol))
        .foreach { text =>
          error(
            Rule.TextBranch,
            s"a branch on the text of ${Names.qualified(text.symbol)}: branch on the problem's case, never its sentence",
            condition.srcPos
          )
        }

  private def producesText(symbol: Symbol)(using Context): Boolean =
    messageNames.contains(Names.qualified(symbol)) || Names.isPrefixOf(wording, Names.qualified(symbol.owner))
