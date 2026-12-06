package com.histmersion.enforcement.rules

import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Contexts.{ctx, Context}
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.core.Symbols.*
import dotty.tools.dotc.core.Types.{AnnotatedType, ExprType, Type}
import dotty.tools.dotc.report
import dotty.tools.dotc.util.SrcPos

final class CapabilityRules(placement: Placement, testSources: Boolean):
  private val capabilityRoots =
    Set("scala.caps.Capability", "scala.caps.SharedCapability", "scala.caps.ExclusiveCapability")
  private val ioClassifier = "com.histmersion.domain.kernel.capability.Io"
  private val pureValues = Set(
    "java.lang.String",
    "scala.Int",
    "scala.Long",
    "scala.Short",
    "scala.Byte",
    "scala.Char",
    "scala.Boolean",
    "scala.Double",
    "scala.Float",
    "scala.Unit",
    "scala.Nothing",
    "scala.math.BigInt",
    "scala.math.BigDecimal",
    "java.time.Instant",
    "java.util.UUID"
  )
  private val containers = Set(
    "scala.Option",
    "scala.Some",
    "scala.util.Either",
    "scala.collection.immutable.List",
    "scala.collection.immutable.Vector",
    "scala.collection.immutable.Seq",
    "scala.collection.immutable.Set",
    "scala.collection.immutable.Map"
  )
  private val anyMembers = Set("equals", "hashCode", "toString", "canEqual")

  private def derivesFrom(symbol: Symbol, names: Set[String])(using Context): Boolean =
    symbol.isClass && symbol.asClass.baseClasses.exists(base => names.contains(Names.qualified(base)))

  def isCapability(symbol: Symbol)(using Context): Boolean = derivesFrom(symbol, capabilityRoots)

  private def isIo(tpe: Type)(using Context): Boolean =
    derivesFrom(tpe.widenDealias.stripAnnots.classSymbol, Set(ioClassifier))

  private def isPublic(symbol: Symbol)(using Context): Boolean =
    !symbol.is(Flags.Private) && !symbol.is(Flags.Protected) && !symbol.privateWithin.exists &&
      !symbol.is(Flags.Synthetic)

  private def tracked(tpe: Type)(using Context): Boolean =
    tpe.widenExpr.dealiasKeepAnnots match
      case _: AnnotatedType                          => true
      case function if defn.isFunctionType(function) => true
      case other                                     =>
        val symbol = other.typeSymbol
        val name = Names.qualified(symbol)
        name.startsWith("com.histmersion.") || pureValues.contains(name) || isCapability(symbol) ||
        (containers.contains(name) || defn.isTupleClass(symbol)) && other.argInfos.forall(tracked)

  def member(symbol: Symbol, parameters: List[ValDef], result: Type, position: SrcPos)(using Context): Unit =
    val owner = symbol.owner
    if owner.isClass && isCapability(owner) && isPublic(symbol) && !symbol.isConstructor &&
      !anyMembers.contains(symbol.name.toString) && !tracked(result)
    then
      report.error(
        Rule.CapabilityMember.message(
          s"${owner.name.toString}.${symbol.name.toString} hands out ${result.widenExpr.show}, a library type capture checking does not track: keep it private to the part that wraps it"
        ),
        position
      )
    if !testSources && placement.isPart("model", "surface") then
      (parameters.map(_.tpt.tpe) :+ result).find(isIo).foreach { io =>
        report.error(
          Rule.Io.message(
            s"${symbol.name.toString} takes or holds ${io.show}, an I/O capability, in a ${placement.part} part: I/O lives behind a port in the infra part"
          ),
          position
        )
      }
    if !testSources && placement.isPart("model") && owner.isClass && isPublic(symbol) && symbol.is(Flags.Method) then
      parameters.foreach(impureFunction)

  private def impureFunction(parameter: ValDef)(using Context): Unit =
    val tpt = parameter.tpt
    val written = tpt.span.exists && !tpt.span.isSynthetic
    def byName: Boolean = parameter.symbol.info match
      case _: ExprType => true
      case _           => false
    if written && !byName &&
      defn.isFunctionType(tpt.tpe.widenDealias.stripAnnots)
    then
      val text = ctx.source.textContent.slice(tpt.span.start, tpt.span.end)
      if text.contains("=>") then
        report.error(
          Rule.Pure.message(
            s"${parameter.name.toString} is an impure function (=>): a model part's rule takes a pure one (->), so it cannot do I/O"
          ),
          parameter.srcPos
        )
