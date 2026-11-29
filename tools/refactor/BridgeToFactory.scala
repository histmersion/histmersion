import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object BridgeToFactory {
  case class Config(targets: List[String] = Nil, factory: String = "of")
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }
}

class BridgeToFactory(config: BridgeToFactory.Config) extends SyntacticRule("BridgeToFactory") {
  def this() = this(BridgeToFactory.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("BridgeToFactory")(BridgeToFactory.Config()).map(new BridgeToFactory(_))

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case a: Term.Apply if config.targets.contains(a.fun.syntax) && a.argClause.values.size == 1 =>
        a.argClause.values.head match {
          case s: Term.Select if s.name.value == "value" => Patch.replaceTree(a, s"${a.fun.syntax}.${config.factory}(${s.qual.syntax})")
          case _ => Patch.empty
        }
    }.asPatch
}
