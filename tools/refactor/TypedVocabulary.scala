import scalafix.v1._
import scala.meta._
import scala.meta.internal.{semanticdb => s}
import metaconfig.{ConfDecoder, Configured, generic}

import java.nio.file.{Files, Paths}
import java.util.concurrent.ConcurrentHashMap
import scala.jdk.CollectionConverters._

object TypedVocabulary {
  case class Config(
      semanticdbRoots: List[String] = List("target/out/jvm/scala-{scalaVersion}", "target/out/sjs1/scala-{scalaVersion}"),
      vocabularies: List[String] = Nil
  )
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }

  val ironValue = "io/github/iltotore/iron/"
  def norm(sym: String): String = sym.replaceAll("[^/.#]*\\$package\\.", "")

  def buildIndex(roots: List[String]): ConcurrentHashMap[String, s.SymbolInformation] = {
    val index = new ConcurrentHashMap[String, s.SymbolInformation]()
    val files = roots.filter(r => Files.isDirectory(Paths.get(r))).flatMap { r =>
      val stream = Files.walk(Paths.get(r))
      try stream.iterator.asScala.filter(p => p.toString.endsWith(".semanticdb") && Files.isRegularFile(p)).toList
      finally stream.close()
    }
    files.asJava.parallelStream().forEach { f =>
      s.TextDocuments.parseFrom(Files.readAllBytes(f)).documents.foreach { d =>
        d.symbols.foreach { i =>
          index.putIfAbsent(if (i.symbol.startsWith("local")) d.uri + "::" + i.symbol else i.symbol, i)
        }
      }
    }
    index
  }

  def relative(p: String): String = {
    val here = Paths.get("").toAbsolutePath.normalize
    val abs = Paths.get(p).toAbsolutePath.normalize
    if (abs.startsWith(here)) here.relativize(abs).toString else p
  }
}

class TypedVocabulary(config: TypedVocabulary.Config, index: ConcurrentHashMap[String, s.SymbolInformation])
    extends SemanticRule("TypedVocabulary") {
  import TypedVocabulary._

  def this() = this(TypedVocabulary.Config(), new ConcurrentHashMap())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("TypedVocabulary")(TypedVocabulary.Config()).map { cfg =>
      new TypedVocabulary(cfg, buildIndex(cfg.semanticdbRoots.map(_.replace("{scalaVersion}", c.scalaVersion))))
    }

  private val owners: Set[String] = config.vocabularies.map(norm).toSet

  override def fix(implicit doc: SemanticDocument): Patch = {
    val path = relative(doc.input match {
      case Input.File(p, _) => p.toString
      case Input.VirtualFile(p, _) => p
      case other => other.toString
    })

    def infoS(sym: String): Option[s.SymbolInformation] =
      if (sym.isEmpty) None else Option(index.get(if (sym.startsWith("local")) path + "::" + sym else sym))
    def ownerOf(sym: String): String = norm(Symbol(sym).owner.value)
    def isStringType(t: s.Type): Boolean = t match {
      case _: s.ConstantType => true
      case r: s.TypeRef => r.symbol == "scala/Predef.String#" || r.symbol == "java/lang/String#"
      case _ => false
    }
    def isConstant(sym: String): Boolean = owners(ownerOf(sym)) && infoS(sym).map(_.signature).exists {
      case v: s.ValueSignature => isStringType(v.tpe)
      case m: s.MethodSignature => m.parameterLists.isEmpty && isStringType(m.returnType)
      case _ => false
    }
    def constantRef(t: Term): Option[String] = t match {
      case n: Term.Name if isConstant(n.symbol.value) => Some(ownerOf(n.symbol.value))
      case Term.Select(_, n) if isConstant(n.symbol.value) => Some(ownerOf(n.symbol.value))
      case _ => None
    }
    def wireObject(owner: String): String = owner + "Wire."
    def symbolOf(t: Term): String = t match {
      case n: Term.Name => norm(n.symbol.value)
      case Term.Select(_, n) => norm(n.symbol.value)
      case _ => ""
    }
    def constructs(fun: Term, owner: String): Boolean = fun match {
      case Term.Select(q, n) if n.value == "apply" => symbolOf(q) == wireObject(owner)
      case other => symbolOf(other) == wireObject(owner)
    }
    def dealias(t: s.Type, depth: Int = 0): s.Type = if (depth > 12) t else t match {
      case a: s.AnnotatedType => dealias(a.tpe, depth + 1)
      case r: s.TypeRef if !r.symbol.startsWith(ironValue) => infoS(r.symbol).map(_.signature) match {
        case Some(ts: s.TypeSignature) if ts.lowerBound == ts.upperBound && ts.upperBound != s.Type.Empty &&
            ts.typeParameters.forall(sc => sc.symlinks.isEmpty && sc.hardlinks.isEmpty) => dealias(ts.upperBound, depth + 1)
        case _ => t
      }
      case _ => t
    }
    def newtypeOf(t: s.Type): Option[String] = dealias(t) match {
      case r: s.TypeRef if r.symbol.startsWith(ironValue) && r.symbol.endsWith("#T#") => r.prefix match {
        case st: s.SingleType => Some(norm(st.symbol))
        case th: s.ThisType => Some(norm(th.symbol))
        case _ => None
      }
      case _ => None
    }
    def resultOf(sym: String): Option[s.Type] = infoS(sym).map(_.signature).collect {
      case v: s.ValueSignature => v.tpe
      case m: s.MethodSignature if m.parameterLists.isEmpty => m.returnType
    }
    def termType(t: Term): Option[s.Type] = t match {
      case n: Term.Name => resultOf(n.symbol.value)
      case sel: Term.Select => resultOf(sel.name.symbol.value)
      case Term.Block(List(only: Term)) => termType(only)
      case _ => None
    }
    def wireValue(t: Term, owner: String): Option[Term] = t match {
      case Term.Select(q, v) if v.value == "value" && v.symbol.value.startsWith(ironValue) &&
          termType(q).flatMap(newtypeOf).contains(wireObject(owner)) => Some(q)
      case _ => None
    }

    doc.tree.collect {
      case o: Defn.Object if owners(norm(o.symbol.value)) =>
        o.templ.body.stats.collect {
          case v @ Defn.Val(_, List(Pat.Var(name)), None, lit: Lit.String) if v.mods.isEmpty || v.mods.forall(_.is[Mod.Final]) =>
            Patch.addRight(name, ": Wire") + Patch.replaceTree(lit, s"Wire(${lit.syntax})")
        }.asPatch
      case a: Term.Apply if a.argClause.values.size == 1 =>
        val arg = a.argClause.values.head
        constantRef(arg).filter(constructs(a.fun, _)).fold(Patch.empty)(_ => Patch.replaceTree(a, arg.syntax))
      case i: Term.ApplyInfix if Set("==", "!=")(i.op.value) && i.argClause.values.size == 1 =>
        val rhs = i.argClause.values.head
        (constantRef(rhs), constantRef(i.lhs)) match {
          case (Some(owner), _) => wireValue(i.lhs, owner).fold(Patch.empty)(q => Patch.replaceTree(i.lhs, q.syntax))
          case (_, Some(owner)) => wireValue(rhs, owner).fold(Patch.empty)(q => Patch.replaceTree(rhs, q.syntax))
          case _ => Patch.empty
        }
    }.asPatch
  }
}
