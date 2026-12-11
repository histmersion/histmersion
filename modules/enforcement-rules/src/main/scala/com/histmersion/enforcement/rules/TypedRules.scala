package com.histmersion
package enforcement.rules

import dotty.tools.dotc.report
import dotty.tools.dotc.ast.tpd.*
import dotty.tools.dotc.core.Constants
import dotty.tools.dotc.core.Flags
import dotty.tools.dotc.core.Constants.Constant
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Decorators.toTypeName
import dotty.tools.dotc.core.StdNames.nme
import dotty.tools.dotc.core.Symbols.*
import dotty.tools.dotc.core.Types.{AnnotatedType, Type}
import dotty.tools.dotc.util.SrcPos

final class TypedRules(placement: Placement, testSources: Boolean, entryPoint: Boolean):
  private val suppressingAnnotations = Set(
    "scala.annotation.nowarn",
    "java.lang.SuppressWarnings",
    "scala.unchecked",
    "scala.annotation.unchecked.uncheckedVariance",
    "scala.annotation.unchecked.uncheckedStable",
    "scala.annotation.unchecked.uncheckedCaptures"
  )
  private val stainlessEscapes = Set(
    "stainless.annotation.extern",
    "stainless.annotation.ignore",
    "stainless.annotation.library",
    "stainless.annotation.dropVCs",
    "stainless.annotation.pure"
  )
  private val verifiedForbiddenCalls = Set(
    "scala.Predef.require",
    "scala.Predef.assert",
    "scala.Predef.assume",
    "scala.Predef.Ensuring.ensuring",
    "scala.Predef.???",
    "scala.sys.error",
    "stainless.lang.choose",
    "stainless.lang.assume"
  )
  private val codecTypes = Set(
    "com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec",
    "com.github.plokhotnyuk.jsoniter_scala.core.JsonKeyCodec",
    "sttp.tapir.Schema",
    "com.augustnagro.magnum.DbCodec"
  )
  private val primitives = Set(
    "java.lang.String",
    "scala.Int",
    "scala.Long",
    "scala.Double",
    "scala.Float",
    "scala.Boolean",
    "scala.Short",
    "scala.Byte",
    "scala.Char",
    "java.util.UUID",
    "java.time.Instant"
  )
  private val helperSuffixes =
    List("Ops", "Utils", "Util", "Helpers", "Helper", "Support", "Syntax", "Functions", "Extensions", "Implicits")
  private val bucketPackages = Set(
    "com.histmersion",
    "com.histmersion.domain",
    "com.histmersion.api",
    "com.histmersion.util",
    "com.histmersion.config",
    "com.histmersion.db",
    "com.histmersion.files",
    "com.histmersion.values",
    "com.histmersion.upstreams",
    "com.histmersion.plugins"
  )
  private val anyMembers = Set("equals", "hashCode", "toString", "canEqual")
  private val capabilities = CapabilityRules(placement, testSources)
  private val kernel = KernelRules(placement, testSources)

  private def error(rule: Rule, text: String, position: SrcPos)(using Context): Unit =
    report.error(rule.message(text), position)

  def check(tree: Tree)(using Context): Unit = traverser.traverse(tree)

  private var enclosingPackage: String = ""

  private object traverser extends TreeTraverser:
    private var synthetic: Int = 0

    def traverse(tree: Tree)(using Context): Unit =
      val enteredSynthetic = tree match
        case definition: MemberDef =>
          definition.symbol.is(Flags.Synthetic) && !definition.symbol.name.toString.contains("$package")
        case _ => false
      if enteredSynthetic then synthetic += 1
      try
        if synthetic == 0 && WrittenCode(tree) then inspect(tree)
        tree match
          case PackageDef(pid, statements) =>
            val outer = enclosingPackage
            enclosingPackage = Names.qualified(pid.symbol)
            try statements.foreach(traverse)
            finally enclosingPackage = outer
          case _: Import        => ()
          case inlined: Inlined => WrittenCode.traverseInline(inlined)(traverse)
          case _                => traverseChildren(tree)
      finally if enteredSynthetic then synthetic -= 1

  private def inspect(tree: Tree)(using Context): Unit =
    tree match
      case packageDef: PackageDef                            => structure(packageDef)
      case definition: MemberDef if definition.symbol.exists => member(definition)
      case Import(expr, selectors)                           =>
        val base = Names.qualified(expr.symbol)
        selectors.foreach(selector => reference(s"$base.${selector.name.toString}", selector.srcPos))
      case Annotated(_, annotation) =>
        annotationRule(Names.qualified(annotation.tpe.typeSymbol), annotation.srcPos)
      case typeTree: TypeTree     => typeAnnotations(typeTree.tpe)
      case Literal(constant)      => literal(constant, tree.srcPos)
      case Match(selector, cases) =>
        wildcard(selector, cases)
        kernel.branch(selector)
      case Try(_, cases, _)     => catchAll(cases)
      case If(condition, _, _)  => kernel.branch(condition)
      case apply: Apply         => call(apply)
      case _: Ident | _: Select => symbolReference(tree)
      case _                    => ()

  private def symbolReference(tree: Tree)(using Context): Unit =
    val symbol = tree.symbol
    if symbol.exists && !tree.span.isSynthetic then
      val name = Names.qualified(symbol)
      reference(name, tree.srcPos)
      tree match
        case Select(qualifier, _) if writtenQualified(qualifier, tree) =>
          error(Rule.Fqn, s"$name is written fully qualified: import it", tree.srcPos)
        case _ => ()
      if symbol.name.toString == "copy" && symbol.owner.is(Flags.CaseClass) && ours(symbol.owner) then
        error(
          Rule.Copy,
          s"${symbol.owner.name.toString}.copy rebuilds a record: update the field through a lens",
          tree.srcPos
        )
      tree match
        case _: Select if symbol.name.toString == "derived" =>
          error(Rule.Derive, s"$name is requested outside a derives clause: write `derives` on the type", tree.srcPos)
        case _ => ()
      if symbol.name.toString == "synchronized" then
        error(Rule.Mutable, "synchronized shares mutable state: keep state immutable or in util.runtime", tree.srcPos)
      if callsIntoPlugin(symbol) && !pluginCallsAllowed then
        error(
          Rule.PluginCall,
          s"$name calls into a plugin outside the guard: make the call inside util.plugins.guard.PluginCall.guarded",
          tree.srcPos
        )

  private def callsIntoPlugin(symbol: Symbol)(using Context): Boolean =
    val owner = symbol.owner
    symbol.is(Flags.Method) && !symbol.isConstructor && !anyMembers.contains(symbol.name.toString) &&
    owner.isClass && owner.is(Flags.Trait) && Names.qualified(owner).startsWith(TypedRules.pluginApi)

  private def pluginCallsAllowed: Boolean =
    placement.isPart("plugin-api", "plugin", "upstream", "plugin-fixture") ||
      enclosingPackage == TypedRules.pluginGuard || enclosingPackage.startsWith(TypedRules.pluginGuard + ".")

  private def writtenQualified(qualifier: Tree, tree: Tree)(using Context): Boolean =
    val owner = qualifier.symbol
    owner.exists && owner.is(Flags.Package) && !owner.isEffectiveRoot && !tree.symbol.is(Flags.Package) &&
    qualifier.span.exists && !qualifier.span.isSynthetic && qualifier.span.start < qualifier.span.end

  private def alias(typeDef: TypeDef)(using Context): Unit =
    val symbol = typeDef.symbol
    if !symbol.isClass && !symbol.is(Flags.Opaque) && !symbol.is(Flags.Synthetic) then
      val target = symbol.info.hiBound.typeSymbol
      if target.exists && target.isClass && target.name.toString == symbol.name.toString &&
        target.owner.enclosingPackageClass.ne(symbol.owner.enclosingPackageClass)
      then
        val advice =
          if symbol.is(Flags.Exported) then s"re-exports ${Names.qualified(target)} from another package: import it"
          else s"aliases ${Names.qualified(target)} from another package: import it"
        error(Rule.Alias, s"type ${symbol.name.toString} $advice", typeDef.srcPos)

  private def reference(name: String, position: SrcPos)(using Context): Unit =
    if placement.isPart("verified") then
      if verifiedForbiddenCalls.contains(name) then
        error(
          Rule.Verified,
          s"$name is not allowed in a verified part: specifications come from stainless.lang.StaticChecks and nothing escapes the proof",
          position
        )
    else if Names.isPrefixOf("stainless", name) then
      error(Rule.Verified, s"$name names Stainless outside a verified part", position)
    kernel.reference(name, position)
    Ban.all.find(_.matches(name)).foreach { ban =>
      if !ban.allowedIn(placement) && !(ban.entryPointsExempt && entryPoint) then
        error(ban.rule, s"$name ${ban.reason}", position)
    }

  private def annotationRule(name: String, position: SrcPos)(using Context): Unit =
    if name == "scala.caps.assumeSafe" && !(placement.trustsPluginApi && !testSources) then
      error(Rule.Suppress, "@assumeSafe is allowed only in plugin-api main sources", position)
    else if suppressingAnnotations.contains(name) then
      error(Rule.Suppress, s"@${name.split('.').last} is not allowed: fix the warning", position)
    else if name == "scala.volatile" then
      error(Rule.Mutable, "@volatile shares mutable state: keep state immutable or in util.runtime", position)
    else if stainlessEscapes.contains(name) then
      error(
        Rule.Verified,
        s"@${name.split('.').last} escapes the proof: prove it, or move it out of the verified part",
        position
      )

  private def typeAnnotations(tpe: Type)(using Context): Unit = tpe match
    case AnnotatedType(parent, annotation) =>
      val tree = annotation.tree
      val span = tree.span
      if WrittenCode(tree) && span.exists && tree.source.textContent.slice(span.start, span.end).startsWith("@") then
        annotationRule(Names.qualified(annotation.symbol), annotation.tree.srcPos)
      typeAnnotations(parent)
    case _ => ()

  private def literal(constant: Constant, position: SrcPos)(using Context): Unit =
    val tag = constant.tag
    if tag == Constants.NullTag then kernel.nullLiteral(position)
    if tag == Constants.StringTag then
      val text = constant.stringValue
      if (text == "user.home" || text == "user.dir") && !entryPoint then
        error(
          Rule.Global,
          s"\"$text\" reads the working directory or home: take UserPaths from the composition",
          position
        )
      if (text.startsWith("http://") || text.startsWith("https://")) && constantsBanned then
        error(Rule.Const, s"the URL $text is a constant in code: it belongs in reference.conf", position)
      if TypedRules.colour(text) && (placement.inArea("web") || placement.inArea("web-kernel")) then
        error(Rule.Style, s"the colour $text is a literal in code: name a token of style.css", position)
    else if (tag == Constants.IntTag || tag == Constants.LongTag) && constantsBanned then
      val number = constant.longValue
      if math.abs(number) > 1024 then
        error(Rule.Const, s"$number is a constant in code: a port, limit or size belongs in reference.conf", position)

  private def constantsBanned: Boolean =
    !testSources && !placement.isPart("config", "verified", "format")

  private def classText(apply: Apply)(using Context): Unit =
    val method = apply.fun.symbol
    if method.exists && TypedRules.classTextChecked(placement, testSources) then
      apply.fun match
        case Apply(_, _) | TypeApply(_, _) => ()
        case _                             =>
          if Names.qualified(method) == TypedRules.htmlInterpolator then
            apply.args.headOption.foreach { context =>
              if stringLiterals(context).exists(TypedRules.writesClass) then
                error(
                  Rule.ClassText,
                  "an html literal writes class= as text: splice Html.classes with cases of the generated Class",
                  apply.srcPos
                )
            }
      apply.fun match
        case Select(key, _) if TypedRules.classKeys.contains(Names.qualified(key.symbol)) =>
          if apply.args.exists(argument => stringLiterals(argument).nonEmpty) then
            error(
              Rule.ClassText,
              "the class attribute is given literal text: pass the generated Class cases' names",
              apply.srcPos
            )
        case _ => ()

  private def stringLiterals(tree: Tree)(using Context): List[String] =
    tree
      .filterSubTrees {
        case Literal(constant) => constant.tag == Constants.StringTag
        case _                 => false
      }
      .collect { case Literal(constant) => constant.stringValue }

  private def call(apply: Apply)(using Context): Unit =
    ArgumentRules.check(apply)
    kernel.call(apply)
    classText(apply)
    val method = apply.fun.symbol
    if method.exists then
      val name = method.name.toString
      if name == "getOrElse" && apply.args.exists(isEmptyString) then
        error(Rule.Empty, "getOrElse(\"\") invents an empty value: keep the Option", apply.srcPos)
      if (name == "toLowerCase" || name == "toUpperCase") && apply.args.isEmpty &&
        Names.qualified(method.owner) == "java.lang.String" && !entryPoint
      then error(Rule.Global, s"String.$name() uses the default locale: pass java.util.Locale.ROOT", apply.srcPos)
      if name == "foldLeft" || name == "foldRight" then
        apply.fun match
          case TypeApply(_, accumulator :: _) if rebuildsPerElement(accumulator.tpe) =>
            error(
              Rule.Fold,
              s"$name rebuilds a ${accumulator.tpe.show} per element: write a @tailrec loop",
              apply.srcPos
            )
          case Apply(TypeApply(_, accumulator :: _), _) if rebuildsPerElement(accumulator.tpe) =>
            error(
              Rule.Fold,
              s"$name rebuilds a ${accumulator.tpe.show} per element: write a @tailrec loop",
              apply.srcPos
            )
          case _ => ()

  private def isEmptyString(tree: Tree): Boolean = tree match
    case Literal(constant) => constant.tag == Constants.StringTag && constant.stringValue.isEmpty
    case _                 => false

  private def rebuildsPerElement(tpe: Type)(using Context): Boolean =
    val cls = tpe.widenDealias.classSymbol
    cls.exists && (cls.is(Flags.CaseClass) || defn.isTupleClass(cls))

  private def wildcard(selector: Tree, cases: List[CaseDef])(using Context): Unit =
    val scrutinee = selector.tpe.widenDealias.classSymbol
    if scrutinee.exists && (scrutinee.is(Flags.Sealed) || scrutinee.is(Flags.Enum)) && ours(scrutinee) then
      cases.foreach { caseDef =>
        if caseDef.guard.isEmpty && isWildcard(caseDef.pat) && !caseDef.span.isSynthetic then
          error(
            Rule.Wildcard,
            s"case _ on ${scrutinee.name.toString} hides a case added later: name every case",
            caseDef.pat.srcPos
          )
      }

  private def catchAll(cases: List[CaseDef])(using Context): Unit =
    if !placement.inArea("boundary-faults") then
      cases.foreach { caseDef =>
        if !caseDef.span.isSynthetic && catchesEverything(caseDef.pat) then
          error(
            Rule.Catch,
            "this case catches every Throwable, fatal ones included: catch NonFatal (an interrupt in its own case), " +
              "or end a process edge with Faults.last",
            caseDef.pat.srcPos
          )
      }

  private def catchesEverything(pattern: Tree)(using Context): Boolean = pattern match
    case Ident(name)       => name eq nme.WILDCARD
    case Bind(_, inner)    => catchesEverything(inner)
    case Typed(inner, tpt) => catchesEverything(inner) && defn.ThrowableType <:< tpt.tpe
    case _                 => false

  private def isWildcard(pattern: Tree)(using Context): Boolean = pattern match
    case Ident(name)     => name eq nme.WILDCARD
    case Typed(inner, _) => isWildcard(inner)
    case Bind(_, inner)  => isWildcard(inner)
    case _               => false

  private def ours(symbol: Symbol)(using Context): Boolean =
    Names.qualified(symbol).startsWith("com.histmersion.")

  private def isPublic(symbol: Symbol)(using Context): Boolean =
    !symbol.is(Flags.Private) && !symbol.is(Flags.Protected) && !symbol.privateWithin.exists &&
      !symbol.is(Flags.Synthetic)

  private def member(definition: MemberDef)(using Context): Unit =
    val symbol = definition.symbol
    symbol.annotations.foreach { annotation =>
      val tree = annotation.tree
      val span = tree.span
      if WrittenCode(tree) && span.exists && tree.source.textContent.slice(span.start, span.end).startsWith("@") then
        annotationRule(Names.qualified(annotation.symbol), tree.srcPos)
    }
    definition match
      case valDef: ValDef =>
        InitRules.check(valDef)
        if symbol.is(Flags.Mutable) && symbol.owner.isClass then
          error(
            Rule.Mutable,
            s"var ${symbol.name.toString} is a mutable field: keep a var local to the one method that needs it",
            definition.srcPos
          )
        given_(symbol, definition.srcPos)
        if symbol.owner.isClass && !symbol.is(Flags.Module) then
          signature(symbol, Nil, valDef.tpt.tpe, definition.srcPos)
          capabilities.member(symbol, Nil, valDef.tpt.tpe, definition.srcPos)
      case defDef: DefDef =>
        given_(symbol, definition.srcPos)
        mainMethod(defDef)
        if symbol.owner.isClass && !symbol.isConstructor then
          signature(symbol, defDef.termParamss.flatten.map(_.tpt.tpe), defDef.tpt.tpe, definition.srcPos)
          closeable(symbol, defDef.tpt.tpe, definition.srcPos)
          capabilities.member(symbol, defDef.termParamss.flatten, defDef.tpt.tpe, definition.srcPos)
      case typeDef: TypeDef if symbol.isClass =>
        classRules(symbol.asClass, typeDef.srcPos)
      case typeDef: TypeDef =>
        alias(typeDef)
      case _ => ()

  private def given_(symbol: Symbol, position: SrcPos)(using Context): Unit =
    kernel.given_(symbol, symbol.info.finalResultType, position)
    if symbol.is(Flags.Given) && !symbol.is(Flags.Param) && !symbol.name.toString.startsWith("derived$") then
      val result = Names.qualified(symbol.info.finalResultType.widenDealias.typeSymbol)
      if result == "scala.CanEqual" && !placement.inArea("newtype") then
        error(Rule.CanEqual, "a hand-written CanEqual: derive it (derives CanEqual) or take it from Newtype", position)
      if codecTypes.contains(result) && !placement.isPart("boundary") then
        error(
          Rule.Derive,
          s"a hand-written ${result.split('.').last} given: request it in a derives clause, the boundary instances do the rest",
          position
        )

  private def signature(symbol: Symbol, parameters: List[Type], result: Type, position: SrcPos)(using Context): Unit =
    if !testSources && placement.isModelLike && isPublic(symbol) && !symbol.is(Flags.Override) &&
      !anyMembers.contains(symbol.name.toString) && !symbol.is(Flags.Given)
    then
      (parameters :+ result)
        .map(_.widenDealias.typeSymbol)
        .find(t => t.exists && primitives.contains(Names.qualified(t))) match
        case Some(primitive) =>
          error(
            Rule.Primitive,
            s"a public definition of a ${placement.part} part takes or returns ${primitive.name.toString} for a concept: use a newtype",
            position
          )
        case None => ()

  private def closeable(symbol: Symbol, result: Type, position: SrcPos)(using Context): Unit =
    val autoCloseable = requiredClass("java.lang.AutoCloseable")
    val implementsLibrary = symbol.allOverriddenSymbols.exists(overridden => !ours(overridden.owner))
    if isPublic(symbol) && !placement.inArea("util.runtime") && !implementsLibrary && result.derivesFrom(autoCloseable)
    then
      error(
        Rule.Closeable,
        s"${symbol.name.toString} hands out a resource: lend it in a bracket of util.runtime",
        position
      )

  private def mainMethod(defDef: DefDef)(using Context): Unit =
    val symbol = defDef.symbol
    val isMain = symbol.annotations.exists(a => Names.qualified(a.symbol) == "scala.main")
    if isMain && !placement.mayDefineMain then
      error(Rule.Main, s"@main ${symbol.name.toString} outside server, cli, web and the tool projects", defDef.srcPos)
    if isMain then
      val pkg = symbol.enclosingPackageClass
      val clash = pkg.info.decls.toList.exists(other =>
        val otherName = other.name.toString.stripSuffix("$")
        other.isType && !other.is(Flags.Synthetic) && otherName != symbol.name.toString &&
        otherName.equalsIgnoreCase(symbol.name.toString)
      )
      if clash then
        error(
          Rule.Main,
          s"@main ${symbol.name.toString} shares its name with a type of its package, ignoring case",
          defDef.srcPos
        )
    if symbol.name.toString == "main" && symbol.owner.is(Flags.ModuleClass) && !isMain then
      error(Rule.Main, "def main in an object: an entry point is a @main def", defDef.srcPos)

  private def classRules(cls: ClassSymbol, position: SrcPos)(using Context): Unit =
    kernel.classDefinition(cls, position)
    val name = cls.name.toString
    if name.endsWith("Service") && ours(cls) && !cls.is(Flags.ModuleClass) then
      if !cls.is(Flags.Trait) then error(Rule.Service, s"$name is a class: a service is a trait", position)
      else
        val companion = cls.companionModule
        def nested(inner: String): Symbol =
          if companion.exists then companion.info.decl(inner.toTypeName).symbol else NoSymbol
        val implementation = nested("Implementation")
        val inMemory = nested("InMemory")
        if !implementation.exists || !implementation.is(Flags.Private) then
          error(Rule.Service, s"$name's companion has no private Implementation", position)
        if !inMemory.exists || !isPublic(inMemory) then
          error(Rule.Service, s"$name's companion has no public InMemory twin", position)
    if cls.is(Flags.CaseClass) && (placement.isPart("wire") || Names.qualified(cls).contains(".stored.")) then
      if cls.primaryConstructor.paramSymss.flatten.exists(_.is(Flags.HasDefault)) then
        error(Rule.Default, s"$name has a default argument: a wire or stored record states every field", position)
    if placement.isClientFacing then
      cls.info.parents.foreach { parent =>
        if Names.qualified(parent.typeSymbol) == "com.histmersion.kernel.Newtype" then
          parent.argInfos.drop(1).headOption.foreach { constraint =>
            if Names.qualified(constraint.typeSymbol) != "io.github.iltotore.iron.constraint.any.Pure" then
              error(
                Rule.Client,
                s"a client newtype is opaque over Pure: ${constraint.show} is checked by the server",
                position
              )
          }
      }

  private def structure(packageDef: PackageDef)(using Context): Unit =
    val pkg = Names.qualified(packageDef.pid.symbol)
    val definitions = packageDef.stats.filter {
      case _: PackageDef => false
      case _: Import     => false
      case _             => true
    }
    if definitions.nonEmpty then
      if pkg == "<empty>" || pkg.isEmpty then error(Rule.Package, "a file without a package clause", packageDef.srcPos)
      else if !placement.admitsPackage(pkg) then
        error(
          Rule.Package,
          s"project ${placement.area} (${placement.part}) may declare packages under ${placement.roots.mkString(" and ")} only, not $pkg",
          packageDef.pid.srcPos
        )
      else if bucketPackages.contains(pkg) then
        error(Rule.Package, s"$pkg is a layer bucket: a type lives in its feature's package", packageDef.pid.srcPos)
      else if pkg.split('.').contains("verified") && !placement.isPart("verified") then
        error(Rule.Package, s"$pkg is a verified package: only a verified part declares it", packageDef.pid.srcPos)
      topLevel(definitions)

  final private case class TopLevel(name: String, symbol: Symbol, position: SrcPos, isObjectOnly: Boolean)

  private def topLevel(definitions: List[Tree])(using Context): Unit =
    val classes = definitions.collect {
      case typeDef: TypeDef if typeDef.symbol.isClass && !typeDef.symbol.name.toString.endsWith("$package$") =>
        typeDef
    }
    val packageObjects = definitions.collect {
      case typeDef: TypeDef if typeDef.symbol.isClass && typeDef.symbol.name.toString.endsWith("$package$") =>
        typeDef
    }
    val packageMembers: List[Tree] = packageObjects.flatMap(_.rhs match
      case template: Template => template.body
      case _                  => Nil)
    val aliases = packageMembers.collect { case alias: TypeDef if !alias.symbol.isClass => alias }
    val loose = packageMembers.collect {
      case defDef: DefDef
          if !defDef.symbol.isConstructor && !defDef.symbol.is(Flags.Synthetic) &&
            !defDef.symbol.annotations.exists(a => Names.qualified(a.symbol) == "scala.main") =>
        defDef
      case valDef: ValDef if !valDef.symbol.is(Flags.Synthetic) && !valDef.symbol.is(Flags.Module) => valDef
    }
    loose.foreach { definition =>
      error(
        Rule.Helper,
        s"top-level ${definition.symbol.name.toString} is free-standing: a function about a type is a member of its companion",
        definition.srcPos
      )
    }
    val entries =
      classes.map { typeDef =>
        val symbol = typeDef.symbol
        TopLevel(symbol.name.toString.stripSuffix("$"), symbol, typeDef.srcPos, symbol.is(Flags.ModuleClass))
      } ++ aliases.map(alias => TopLevel(alias.symbol.name.toString, alias.symbol, alias.srcPos, isObjectOnly = false))
    val typeNames = entries.filterNot(_.isObjectOnly).map(_.name).toSet
    val sealedHere = entries.filter(e => e.symbol.isClass && e.symbol.is(Flags.Sealed)).map(_.symbol).toSet
    def group(entry: TopLevel): String =
      val parentSealed = if entry.symbol.isClass then
        entry.symbol.asClass.info.parents.map(_.typeSymbol).find(sealedHere.contains).map(_.name.toString)
      else None
      parentSealed.getOrElse {
        val base = entry.name.stripSuffix("Rule")
        if entry.name.endsWith("Rule") && entries.exists(_.name == base) then base else entry.name
      }
    val groups = entries.groupBy(group).toList.sortBy((_, members) => members.map(_.position.span.start).min)
    groups.drop(1).foreach { (name, members) =>
      error(Rule.OneType, s"$name is a second top-level type in this file: one type per file", members.head.position)
    }
    entries.filter(_.isObjectOnly).foreach { obj =>
      if !typeNames.contains(obj.name) then
        val pkgClass = obj.symbol.owner
        val singular = List(obj.name.stripSuffix("es"), obj.name.stripSuffix("s")).filter(_ != obj.name)
        val pluralOf = singular.find(single => pkgClass.info.decl(single.toTypeName).symbol.exists)
        helperSuffixes.find(obj.name.endsWith) match
          case Some(suffix) =>
            error(
              Rule.Helper,
              s"object ${obj.name} is a helper ($suffix): put the functions on their type's companion",
              obj.position
            )
          case None =>
            pluralOf.foreach { single =>
              error(
                Rule.Helper,
                s"object ${obj.name} is the plural of $single: put the functions on $single's companion",
                obj.position
              )
            }
    }
    entries.filterNot(_.isObjectOnly).foreach(entry => prefixed(entry.name, entry.symbol.owner, entry.position))

  private val components = List(
    "Service",
    "Routes",
    "Tools",
    "Controllers",
    "Markdown",
    "Html",
    "Repo",
    "Store",
    "Operations",
    "Plan",
    "Rules",
    "Data",
    "State",
    "Jobs",
    "Exchange",
    "Wiring",
    "Suite",
    "Fixtures",
    "Contract",
    "Laws",
    "View",
    "Page",
    "Endpoints"
  )

  private def prefixed(name: String, pkgClass: Symbol, position: SrcPos)(using Context): Unit =
    if !components.exists(name.endsWith) then
      val entity = (1 until name.length).iterator
        .filter(cut => name.charAt(cut).isUpper)
        .map(cut => name.substring(0, cut))
        .find(prefix => pkgClass.info.decl(prefix.toTypeName).symbol.exists)
      entity.foreach { owner =>
        error(
          Rule.Prefix,
          s"$name is a property of $owner: make it a member of $owner's companion ($owner.${name.stripPrefix(owner)})",
          position
        )
      }

object TypedRules:
  private val hexColour = """#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})""".r
  private val functionColour = """(?i)(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch)\(.*\)""".r
  private val pluginApi = "com.histmersion.plugin.api."
  private val pluginGuard = "com.histmersion.util.plugins.guard"

  def colour(text: String): Boolean =
    val trimmed = text.trim
    hexColour.matches(trimmed) || functionColour.matches(trimmed)

  private val classAttribute = """(?i)(?<![A-Za-z0-9_:-])class\s*=""".r

  def writesClass(literalPart: String): Boolean = classAttribute.findFirstIn(literalPart).isDefined

  val htmlInterpolator: String = "com.histmersion.api.kernel.Html.html"

  val classKeys: Set[String] = Set(
    "com.raquo.laminar.defs.complex.ComplexHtmlKeys.cls",
    "com.raquo.laminar.defs.complex.ComplexHtmlKeys.className",
    "com.raquo.laminar.defs.complex.ComplexSvgKeys.cls",
    "com.raquo.laminar.defs.complex.ComplexSvgKeys.className"
  )

  def classTextChecked(placement: Placement, testSources: Boolean): Boolean =
    !testSources || placement.inArea("web") || placement.inArea("web-kernel")
