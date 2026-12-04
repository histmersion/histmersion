import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object RetargetArguments {
  case class Config(
      calls: Map[String, List[Int]] = Map.empty,
      terms: Map[String, String] = Map.empty,
      types: Map[String, String] = Map.empty,
      imports: List[String] = Nil
  )
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }
}

class RetargetArguments(config: RetargetArguments.Config) extends SemanticRule("RetargetArguments") {
  def this() = this(RetargetArguments.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("RetargetArguments")(RetargetArguments.Config()).map(new RetargetArguments(_))

  private def importerOf(path: String): Importer = {
    implicit val dialect: Dialect = dialects.Scala3
    s"import $path".parse[Stat].get.asInstanceOf[Import].importers.head
  }

  private def outermost(patches: List[(Tree, Patch)]): List[Patch] = {
    val trees = patches.map(_._1)
    patches.collect {
      case (t, p) if !trees.exists(o => (o ne t) && o.pos.start <= t.pos.start && t.pos.end <= o.pos.end) => p
    }
  }

  override def fix(implicit doc: SemanticDocument): Patch = {
    val found = doc.tree.collect {
      case a: Term.Apply if config.calls.contains(a.fun.symbol.value) =>
        config.calls(a.fun.symbol.value).flatMap(i => a.argClause.values.lift(i).toList).flatMap { arg =>
          arg.collect {
            case t @ (_: Term.Name | _: Term.Select) if config.terms.contains(t.symbol.value) =>
              (t: Tree) -> Patch.replaceTree(t, config.terms(t.symbol.value))
            case t @ (_: Type.Name | _: Type.Select) if config.types.contains(t.symbol.value) =>
              (t: Tree) -> Patch.replaceTree(t, config.types(t.symbol.value))
          }
        }
    }.flatten
    val distinct = found.groupBy(_._1.pos.start).values.map(_.head).toList
    val converted = outermost(distinct)
    if (converted.isEmpty) Patch.empty
    else {
      val present = doc.tree.collect { case i: Importer => i.syntax }.toSet
      val missing = config.imports.filterNot(p => present.contains(importerOf(p).syntax))
      converted.asPatch + importsAfterPackage(doc.tree, missing)
    }
  }

  private def importsAfterPackage(tree: Tree, paths: List[String]): Patch = {
    def inner(t: Tree): List[Stat] = t match {
      case s: Source => s.stats.collectFirst { case p: Pkg => inner(p) }.getOrElse(s.stats)
      case p: Pkg    => p.stats.collectFirst { case q: Pkg => inner(q) }.getOrElse(p.stats)
      case _         => Nil
    }
    val stats = inner(tree)
    if (paths.isEmpty) Patch.empty
    else
      stats.takeWhile(_.is[Import]).lastOption match {
        case Some(last) => Patch.addRight(last, paths.map("\nimport " + _).mkString)
        case None =>
          stats.headOption.map(s => Patch.addLeft(s, paths.map("import " + _ + "\n").mkString + "\n")).getOrElse(Patch.empty)
      }
  }
}
