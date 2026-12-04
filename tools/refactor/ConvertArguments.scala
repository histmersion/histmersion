import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object ConvertArguments {
  case class Call(index: Int = 0, suffix: String = "")
  object Call {
    implicit val surface: generic.Surface[Call] = generic.deriveSurface[Call]
    implicit val decoder: ConfDecoder[Call] = generic.deriveDecoder(Call()).noTypos
  }
  case class Config(calls: Map[String, Call] = Map.empty, imports: List[String] = Nil)
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }
}

class ConvertArguments(config: ConvertArguments.Config) extends SemanticRule("ConvertArguments") {
  def this() = this(ConvertArguments.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("ConvertArguments")(ConvertArguments.Config()).map(new ConvertArguments(_))

  private def importerOf(path: String): Importer = {
    implicit val dialect: Dialect = dialects.Scala3
    s"import $path".parse[Stat].get.asInstanceOf[Import].importers.head
  }

  private def simple(t: Term): Boolean = t match {
    case _: Term.Name | _: Term.Select | _: Term.Apply | _: Term.ApplyType | _: Term.Placeholder => true
    case _                                                                                       => false
  }

  override def fix(implicit doc: SemanticDocument): Patch = {
    val converted = doc.tree.collect {
      case a: Term.Apply if config.calls.contains(a.fun.symbol.value) =>
        val call = config.calls(a.fun.symbol.value)
        a.argClause.values.lift(call.index) match {
          case Some(arg: Term) if simple(arg) => Patch.addRight(arg, call.suffix)
          case Some(arg: Term)                => Patch.addLeft(arg, "(") + Patch.addRight(arg, ")" + call.suffix)
          case _                              => Patch.empty
        }
    }
    if (converted.forall(_.isEmpty)) Patch.empty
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
