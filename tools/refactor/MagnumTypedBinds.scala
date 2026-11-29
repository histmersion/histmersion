import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object MagnumTypedBinds {
  case class Config(importInto: List[String] = Nil)
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }
  val Import = "com.histmersion.util.database.NewtypeColumns.given"
}

class MagnumTypedBinds(config: MagnumTypedBinds.Config) extends SyntacticRule("MagnumTypedBinds") {
  import MagnumTypedBinds._

  def this() = this(MagnumTypedBinds.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("MagnumTypedBinds")(this.config).map(new MagnumTypedBinds(_))

  private def isPath(t: Term): Boolean = t match {
    case _: Term.Name                       => true
    case Term.Select(q, _)                  => isPath(q)
    case Term.Apply.After_4_6_0(f, Term.ArgClause(args, _)) => isPath(f) && args.forall {
        case _: Lit => true
        case _      => false
      }
    case _ => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val path = doc.input match {
      case Input.VirtualFile(p, _) => p
      case Input.File(p, _)        => p.toString
      case other                   => other.syntax
    }
    val strips = doc.tree.collect {
      case i: Term.Interpolate if i.prefix.value == "sql" =>
        i.args.collect {
          case s @ Term.Select(q, Term.Name("value")) if isPath(q) => s
          case Term.Block(List(s @ Term.Select(q, Term.Name("value")))) if isPath(q) => s
        }
    }.flatten
    val patches = strips.map(s => Patch.replaceTree(s, s.asInstanceOf[Term.Select].qual.syntax))
    val hasImport = doc.tree.collect {
      case i: Importer if i.syntax == Import || (i.ref.syntax == "com.histmersion.util.database.NewtypeColumns" &&
            i.importees.exists(_.is[Importee.Given])) => i
    }.nonEmpty
    val named = config.importInto.exists(f => path.endsWith(f))
    val addImport =
      if (!hasImport && (strips.nonEmpty || named)) Patch.addGlobalImport(importer"com.histmersion.util.database.NewtypeColumns.given")
      else Patch.empty
    patches.asPatch + addImport
  }
}
