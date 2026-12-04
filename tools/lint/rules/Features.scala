package com.histmersion.linting

import java.nio.file.{Files, Paths}
import java.util.concurrent.ConcurrentHashMap
import metaconfig.Configured
import scala.jdk.CollectionConverters.*
import scala.meta.*
import scala.meta.internal.semanticdb as s
import scalafix.v1.*

object Features:

  val Owned: Set[String] = Set("Visibility", "FeatureBoundary")

  val Wired: Set[String] = Set("Visibility")

  val Domains: List[String] = Architecture.Place.Domains :+ Architecture.Place.Personal

  final case class Feature(domain: String, feature: Option[String]):
    def show: String = domain + feature.fold("")("." + _)

  def unitOf(pkg: String): Option[Feature] = pkg.split('.').toList match
    case "com" :: "histmersion" :: "domain" :: d :: rest if Domains.contains(d) => Some(Feature(d, rest.headOption))
    case _                                                                     => None

  def featurePackage(pkg: String): Option[String] = pkg.split('.').toList match
    case "com" :: "histmersion" :: "domain" :: d :: rest if Domains.contains(d) =>
      Some(("com.histmersion.domain" :: d :: rest.take(1)).mkString("."))
    case "com" :: "histmersion" :: "util" :: area :: _ => Some(s"com.histmersion.util.$area")
    case _                                              => None

  def packageOf(sym: String): String = sym.take(math.max(0, sym.lastIndexOf('/'))).replace('/', '.')

  private val Descriptor = "^([^.#(\\[]+)(\\([^)]*\\))?([.#])".r

  def topLevel(sym: String): Option[String] =
    val slash = sym.lastIndexOf('/')
    if slash < 0 || slash == sym.length - 1 then None
    else
      Descriptor.findFirstMatchIn(sym.substring(slash + 1)).flatMap { m =>
        val owner = sym.substring(0, slash + 1 + m.end)
        if !owner.endsWith("$package.") then Some(owner)
        else Descriptor.findFirstMatchIn(sym.substring(owner.length)).map(n => owner + n.matched)
      }

  def path(sym: String, top: String): List[String] =
    if !sym.startsWith(top) then Nil
    else
      Iterator
        .unfold(top) { at =>
          Descriptor.findFirstMatchIn(sym.substring(at.length)).map(m => at + m.matched).map(n => (n, n))
        }
        .toList

  def nameOf(top: String): String =
    val last = top.substring(top.lastIndexOf('/') + 1)
    val member = if last.contains("$package.") then last.substring(last.indexOf("$package.") + 9) else last
    member.takeWhile(c => c != '.' && c != '#' && c != '(')

  final case class Index(refs: Map[String, Set[String]], packages: Map[String, String])

  private val indexCache = new ConcurrentHashMap[String, Index]()

  def index(scalaVersion: String): Index =
    indexCache.computeIfAbsent(scalaVersion, v => buildIndex(Project.semanticdbRoots(v)))

  private val PackageClause = "(?m)^package ([\\w.]+)".r

  def packageOfText(raw: String): String = PackageClause.findAllMatchIn(raw).map(_.group(1)).mkString(".")

  private def buildIndex(roots: List[String]): Index =
    val refs = new ConcurrentHashMap[String, java.util.Set[String]]()
    val files = roots.filter(r => Files.isDirectory(Paths.get(r))).flatMap { r =>
      val stream = Files.walk(Paths.get(r))
      try
        stream.iterator.asScala
          .filter(p => p.toString.endsWith(".semanticdb") && !p.toString.contains("/classes/"))
          .toList
      finally stream.close()
    }
    files.asJava.parallelStream().forEach { f =>
      s.TextDocuments.parseFrom(Files.readAllBytes(f)).documents.foreach { d =>
        d.occurrences.foreach { o =>
          if o.role == s.SymbolOccurrence.Role.REFERENCE && o.symbol.startsWith("com/histmersion/") then
            topLevel(o.symbol).foreach(t => refs.computeIfAbsent(t, _ => ConcurrentHashMap.newKeySet[String]()).add(d.uri))
        }
      }
    }
    val packages = Project.texts.map(t => t.ref.rel -> packageOfText(t.raw)).toMap
    Index(refs.asScala.view.mapValues(_.asScala.toSet).toMap, packages)

  def isTest(rel: String): Boolean = rel.contains("/src/test/") || rel.contains("/src/test-fixture/")

  import s.SymbolInformation.{Kind, Property}

  def has(i: s.SymbolInformation, p: Property): Boolean = (i.properties & p.value) != 0

  type Info = String => Option[s.SymbolInformation]

  private def parents(i: s.SymbolInformation): List[String] = i.signature match
    case c: s.ClassSignature => c.parents.toList.collect { case r: s.TypeRef => r.symbol }
    case _                   => Nil

  private def declarations(i: s.SymbolInformation): List[String] = i.signature match
    case c: s.ClassSignature => c.declarations.toList.flatMap(_.symlinks)
    case _                   => Nil

  private def isNewtype(i: s.SymbolInformation): Boolean =
    parents(i).exists(p => p == "com/histmersion/Newtype#" || p.startsWith("io/github/iltotore/iron/"))

  private def isNamespace(i: s.SymbolInformation, info: Info): Boolean =
    declarations(i).forall { d =>
      d.endsWith("<init>().") || info(d).forall { m =>
        m.kind match
          case Kind.TYPE | Kind.CLASS | Kind.TRAIT | Kind.OBJECT | Kind.INTERFACE => true
          case Kind.METHOD | Kind.FIELD => has(m, Property.GIVEN) || has(m, Property.IMPLICIT)
          case _                        => false
      }
    }

  private def isContribution(i: s.SymbolInformation, info: Info): Boolean =
    parents(i).exists(p => p.startsWith("com/histmersion/") && info(p).exists(_.kind == Kind.TRAIT))

  def category(top: String, info: Info): String =
    val name = nameOf(top)
    def named: Option[String] =
      if name.endsWith("Repo") then Some("repo")
      else if name.endsWith("Row") || name.endsWith("Rows") then Some("row")
      else if name.endsWith("Controllers") || name.endsWith("Controller") then Some("controllers")
      else if name.endsWith("Routes") || name.endsWith("Tools") then Some("routes")
      else None
    info(top) match
      case None => "unknown"
      case Some(i) =>
        i.kind match
          case Kind.OBJECT =>
            val companion = top.dropRight(1) + "#"
            info(companion) match
              case Some(_) => "companion-of-" + category(companion, info)
              case None =>
                named.getOrElse {
                  if isNewtype(i) then "newtype"
                  else if isNamespace(i, info) then "namespace"
                  else if isContribution(i, info) then "contribution"
                  else "functions"
                }
          case Kind.TRAIT =>
            if name.endsWith("Service") then "service-trait"
            else named.getOrElse(if has(i, Property.SEALED) then "sealed" else "trait")
          case Kind.CLASS =>
            if has(i, Property.ENUM) then "enum"
            else
              named.getOrElse {
                if name.endsWith("Service") then "service-class"
                else if has(i, Property.CASE) then "case-class"
                else if has(i, Property.SEALED) then "sealed"
                else if has(i, Property.ABSTRACT) then "abstract-class"
                else "class"
              }
          case Kind.TYPE               => "type"
          case Kind.METHOD | Kind.MACRO => "def"
          case Kind.FIELD              => "val"
          case other                   => other.toString.toLowerCase

  val Open: Set[String] = Set("service-trait", "service-class", "trait", "sealed", "case-class", "enum", "type", "newtype", "namespace",
    "contribution") ++ Set("case-class", "enum", "sealed", "trait", "type").map("companion-of-" + _)

  def exportedTypeOf(term: String): String = term.stripSuffix("().") + "#"

  def throughType(sym: String, top: String, info: Info): Boolean =
    path(sym, top).exists { p =>
      p.endsWith("#") || info(p).exists { i =>
        i.kind == Kind.TYPE || (i.kind == Kind.OBJECT && (info(p.dropRight(1) + "#").nonEmpty || isNewtype(i))) ||
        (i.kind == Kind.METHOD && p.endsWith("().") && info(exportedTypeOf(p)).exists(_.kind == Kind.TYPE))
      }
    }

  def crossing(from: Feature, sym: String, info: Info): Option[(String, Feature, String)] =
    topLevel(sym).flatMap { top =>
      unitOf(packageOf(top)).flatMap { to =>
        val other =
          to.domain != from.domain || (from.feature.nonEmpty && to.feature.nonEmpty && to.feature != from.feature)
        if !other || throughType(sym, top, info) then None
        else
          val kind = category(top, info)
          Option.when(!Open(kind))((kind, to, nameOf(top)))
      }
    }

  def inImport(t: Tree): Boolean = t.parent.exists {
    case _: Importer | _: Import => true
    case _: Importee | _: Term.Select | _: Term.Name => inImport(t.parent.get)
    case _ => false
  }

  def inImportStatement(t: Tree): Boolean = t.parent.exists {
    case _: Import                         => true
    case _: Export                         => false
    case _: Importer | _: Importee | _: Term.Select | _: Term.Name => inImportStatement(t.parent.get)
    case _                                 => false
  }

  def outermost(n: Name): Name =
    val node: Tree = n.parent match
      case Some(s: Term.Select) if s.name eq n => s
      case Some(s: Type.Select) if s.name eq n => s
      case _                                    => n
    node.parent match
      case Some(Term.Select(q, name)) if q eq node => name
      case Some(Type.Select(q, name)) if q eq node => name
      case _                                        => n

  def referenced(n: Name, info: Info)(using SemanticDocument): String =
    val selected = if n.symbol.value.endsWith("/") then n else outermost(n)
    val sym = if selected.symbol.isNone then n.symbol.value else selected.symbol.value
    val asType = sym.dropRight(1) + "#"
    if sym.endsWith(".") && inImport(n) && info(asType).nonEmpty then asType else sym

  def importerOf(t: Tree): Option[Importer] = t.parent.flatMap {
    case i: Importer => Some(i)
    case p           => importerOf(p)
  }

  def importOnly(n: Name): Boolean = importerOf(n).exists { i =>
    if inImportStatement(n) then
      !i.importees.exists {
        case _: Importee.Given | _: Importee.GivenAll => true
        case _                                        => false
      }
    else
      Tolerance.encloses(i.ref, n.pos) && i.importees.forall {
        case _: Importee.Name | _: Importee.Rename | _: Importee.Unimport => true
        case _                                                            => false
      }
  }

  val Surfaces: List[String] = List("Routes", "Tools")

  def surface(rel: String): Boolean =
    val base = rel.substring(rel.lastIndexOf('/') + 1).stripSuffix(".scala")
    Surfaces.exists(base.endsWith)

  def boundaryFindings(rel: String, pkg: String, info: Info)(using doc: SemanticDocument): List[Finding] =
    unitOf(pkg).filterNot(_ => isTest(rel)).toList.flatMap { from =>
      val seen = scala.collection.mutable.Set.empty[String]
      doc.tree.collect {
        case n: Name if !n.symbol.isNone && n.symbol.value.startsWith("com/histmersion/domain/") =>
          Option
            .unless(importOnly(n))(referenced(n, info))
            .flatMap(crossing(from, _, info))
            .filterNot((kind, _, _) => surface(rel) && kind.endsWith("controllers"))
            .filter((_, to, name) => seen.add(to.show + "." + name))
            .map {
            (kind, to, name) =>
              Finding(
                "FeatureBoundary",
                n.pos,
                s"${from.show} reaches ${to.show}'s $kind $name: another feature only through its service trait, its types and the interfaces it offers"
              )
          }
      }.flatten
    }

  def boundaryOf(i: s.SymbolInformation): Option[String] = i.access match
    case s.PrivateWithinAccess(sym) if sym.endsWith("/") => Some(sym.stripSuffix("/").replace('/', '.'))
    case s.PrivateWithinAccess(_) | _: s.PrivateAccess | _: s.PrivateThisAccess => None
    case _                                                                      => Some("")

  def commonPackage(pkgs: Iterable[String]): String =
    pkgs
      .map(_.split('.').toList)
      .reduceOption((a, b) => a.zip(b).takeWhile(_ == _).map(_._1))
      .getOrElse(Nil)
      .mkString(".")

  def depth(pkg: String): Int = if pkg.isEmpty then 0 else pkg.count(_ == '.') + 1

  def within(inner: String, outer: String): Boolean = inner == outer || inner.startsWith(outer + ".")

  def qualifier(pkg: String): String = s"private[${pkg.split('.').last}]"

  def shown(boundary: Option[String]): String = boundary match
    case Some("") => "public"
    case Some(p)  => qualifier(p)
    case None     => "private"

  def need(syms: List[String], rel: String, pkg: String, idx: Index): Option[String] =
    val users = syms.flatMap(idx.refs.getOrElse(_, Set.empty)).filterNot(_ == rel).flatMap(idx.packages.get)
    val common = commonPackage(pkg :: users)
    Option.when(depth(common) >= 4)(common)

  final case class Issue(definition: Tree, name: Name, message: String, fix: Option[String]):
    def finding: Finding = Finding("Visibility", name.pos, message)

  def isStore(name: String): Boolean = name.endsWith("Repo") || name.endsWith("Row")

  def judge(name: String, declared: String, needed: Option[String], home: Option[String]): Option[(String, Option[String])] =
    val store = home.filter(_ => isStore(name))
    val fix = needed.filter(n => depth(n) > depth(declared) && store.forall(within(n, _)))
    store.filterNot(within(declared, _)) match
      case Some(h) =>
        Some(s"$name is ${shown(Some(declared))}: a repository or a row is ${qualifier(h)} (or narrower), invisible outside its feature" -> fix)
      case None =>
        fix.map(n => s"$name is ${shown(Some(declared))} but only ${n.stripPrefix("com.histmersion.")} names it: ${qualifier(n)}" -> fix)

  def topDefinitions(tree: Tree): List[(Tree, Name)] = Tolerance.topLevelDefinitions(tree).flatMap {
    case c: Defn.Class  => List(c -> c.name)
    case t: Defn.Trait  => List(t -> t.name)
    case o: Defn.Object => List(o -> o.name)
    case e: Defn.Enum   => List(e -> e.name)
    case t: Defn.Type   => List(t -> t.name)
    case _              => Nil
  }

  def visibilityIssues(rel: String, pkg: String, info: Info, idx: Index)(using doc: SemanticDocument): List[Issue] =
    if isTest(rel) then Nil
    else
      val tops = topDefinitions(doc.tree)
      val pairs = tops.groupBy(_._2.value)
      val inDomain = unitOf(pkg).nonEmpty
      val judged = tops.flatMap { (d, n) =>
        val syms = pairs
          .getOrElse(n.value, Nil)
          .map(_._2.symbol.value)
          .filterNot(_.isEmpty)
          .flatMap(sym => List(sym, sym.dropRight(1) + "#", sym.dropRight(1) + "."))
          .distinct
        val home = featurePackage(pkg)
        val judgedHere = inDomain || home.exists(_ => isStore(n.value))
        info(n.symbol.value).filter(_ => judgedHere).flatMap(boundaryOf).flatMap { declared =>
          val needed = need(syms, rel, pkg, idx).filter(_ => inDomain || isStore(n.value))
          judge(n.value, declared, needed, home).map((message, fix) => Issue(d, n, message, fix))
        }
      }
      val implementations = tops.collect { case (o: Defn.Object, n) if n.value.endsWith("Service") => o }.flatMap { o =>
        o.templ.body.stats.collect {
          case c: Defn.Class
              if c.name.value == "Implementation" && info(c.name.symbol.value).flatMap(boundaryOf).nonEmpty =>
            Issue(c, c.name, s"${o.name.value}.Implementation is visible: a service's implementation is private", None)
        }
      }
      judged ++ implementations

  def visibilityFindings(rel: String, pkg: String, info: Info, idx: Index)(using doc: SemanticDocument): List[Finding] =
    visibilityIssues(rel, pkg, info, idx).map(_.finding)

  def restrict(d: Tree, qualified: String): Patch =
    val mods = Tolerance.modsOf(d)
    val access = mods.collectFirst { case m @ (_: Mod.Private | _: Mod.Protected) => m }
    access match
      case Some(m) => Patch.replaceTree(m, qualifier(qualified))
      case None =>
        val annotationsEnd = mods.collect { case a: Mod.Annot => a.pos.end }.maxOption.getOrElse(d.pos.start)
        d.tokens
          .find(t => t.start >= annotationsEnd && !t.is[Token.Whitespace] && !t.is[Token.Comment])
          .map(t => Patch.addLeft(t, qualifier(qualified) + " "))
          .getOrElse(Patch.empty)

  def findings(scalaVersion: String, rules: Set[String])(using doc: SemanticDocument): List[Finding] =
    val rel = Project.relative(doc)
    val project = Project.semantic(scalaVersion)
    val info: Info = sym => Option(project.symbols.get(sym))
    val pkg = packageOfText(doc.input.text)
    if Project.staleSemanticdb(doc) then
      List(Finding("SemanticDB", doc.tree.pos, "stale SemanticDB: compile this module (sbt compile Test/compile)"))
    else
      (if rules("FeatureBoundary") then boundaryFindings(rel, pkg, info) else Nil) ++
        (if rules("Visibility") then visibilityFindings(rel, pkg, info, index(scalaVersion)) else Nil)

final class FeatureLint(scalaVersion: String) extends SemanticRule("FeatureLint"):
  def this() = this("")

  override def withConfiguration(config: Configuration): Configured[Rule] =
    Configured.ok(new FeatureLint(config.scalaVersion))

  override def fix(using doc: SemanticDocument): Patch =
    Tolerance.patch(Tolerance.diagnostics(Features.findings(scalaVersion, Features.Owned), doc.tree, Features.Owned))

final class VisibilityLint(scalaVersion: String) extends SemanticRule("VisibilityLint"):
  def this() = this("")

  override def withConfiguration(config: Configuration): Configured[Rule] =
    Configured.ok(new VisibilityLint(config.scalaVersion))

  override def fix(using doc: SemanticDocument): Patch =
    Tolerance.patch(Tolerance.diagnostics(Features.findings(scalaVersion, Features.Wired), doc.tree, Features.Wired))

final class VisibilityFix(scalaVersion: String) extends SemanticRule("VisibilityFix"):
  def this() = this("")

  override def withConfiguration(config: Configuration): Configured[Rule] =
    Configured.ok(new VisibilityFix(config.scalaVersion))

  override def fix(using doc: SemanticDocument): Patch =
    if Project.staleSemanticdb(doc) then Patch.empty
    else
      val rel = Project.relative(doc)
      val project = Project.semantic(scalaVersion)
      val info: Features.Info = sym => Option(project.symbols.get(sym))
      val pkg = Features.packageOfText(doc.input.text)
      Features
        .visibilityIssues(rel, pkg, info, Features.index(scalaVersion))
        .flatMap(i => i.fix.map(Features.restrict(i.definition, _)))
        .asPatch

final class FeatureBaseline(scalaVersion: String) extends SemanticRule("FeatureBaseline"):
  def this() = this("")

  override def withConfiguration(config: Configuration): Configured[Rule] =
    Configured.ok(new FeatureBaseline(config.scalaVersion))

  override def fix(using doc: SemanticDocument): Patch =
    Baseline.tolerations(Features.findings(scalaVersion, Features.Wired), doc.tree, Project.relative(doc))
