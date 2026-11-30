import scalafix.v1._
import scala.meta._

class LocaleFreeCase extends SyntacticRule("LocaleFreeCase") {
  private val conversions = Set("toLowerCase", "toUpperCase")
  private val root = "java.util.Locale.ROOT"

  private def calledWith(select: Term.Select): Option[Term.Apply] = select.parent.collect {
    case a: Term.Apply if a.fun eq select => a
  }

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case s @ Term.Select(_, Term.Name(n)) if conversions(n) =>
        calledWith(s) match {
          case None                                  => Patch.addRight(s.name, s"($root)")
          case Some(a) if a.argClause.values.isEmpty => Patch.addLeft(a.tokens.last, root)
          case Some(_)                               => Patch.empty
        }
    }.asPatch
}
