import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object WrapLiteralArgs {
  case class Call(method: String = "", wrap: Map[String, String] = Map.empty)
  object Call {
    implicit val surface: generic.Surface[Call] = generic.deriveSurface[Call]
    implicit val decoder: ConfDecoder[Call] = generic.deriveDecoder(Call()).noTypos
  }
  case class Config(calls: List[Call] = Nil)
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }
}

class WrapLiteralArgs(config: WrapLiteralArgs.Config) extends SemanticRule("WrapLiteralArgs") {
  import WrapLiteralArgs._

  def this() = this(WrapLiteralArgs.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("WrapLiteralArgs")(WrapLiteralArgs.Config()).map(new WrapLiteralArgs(_))

  private val byMethod: Map[String, Map[Int, String]] =
    config.calls.map(c => c.method -> c.wrap.map { case (i, w) => i.toInt -> w }).toMap

  override def fix(implicit doc: SemanticDocument): Patch = {
    def symbolOf(fun: Term): String = fun match {
      case n: Term.Name => n.symbol.value
      case Term.Select(_, n) => n.symbol.value
      case Term.ApplyType(f, _) => symbolOf(f)
      case _ => ""
    }
    doc.tree.collect {
      case a: Term.Apply if byMethod.contains(symbolOf(a.fun)) =>
        val wraps = byMethod(symbolOf(a.fun))
        a.argClause.values.zipWithIndex.collect {
          case (l: Lit.String, i) if wraps.contains(i) => Patch.replaceTree(l, s"${wraps(i)}(${l.syntax})")
          case (Term.Assign(_, l: Lit.String), i) if wraps.contains(i) => Patch.replaceTree(l, s"${wraps(i)}(${l.syntax})")
        }.asPatch
    }.asPatch
  }
}
