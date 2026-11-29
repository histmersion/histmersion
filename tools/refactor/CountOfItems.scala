import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object CountOfItems {
  case class Config(names: List[String] = Nil)
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }

  def path(t: Term): Boolean = t match {
    case _: Term.Name => true
    case Term.Select(q, _) => path(q)
    case _ => false
  }
}

class CountOfItems(config: CountOfItems.Config) extends SyntacticRule("CountOfItems") {
  import CountOfItems._

  def this() = this(CountOfItems.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("CountOfItems")(CountOfItems.Config()).map(new CountOfItems(_))

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case a: Term.Apply if config.names.contains(a.fun.syntax) && a.argClause.values.size == 1 =>
        a.argClause.values.head match {
          case Term.Select(items, size) if Set("size", "length")(size.value) && path(items) =>
            Patch.replaceTree(a, s"${a.fun.syntax}.of(${items.syntax})")
          case _ => Patch.empty
        }
    }.asPatch
}
