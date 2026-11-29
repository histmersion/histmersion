import scalafix.v1._
import scala.meta._

/** Issue #154: `(Some(2014)).map(Year.apply)` hides a literal construction behind a constructor passed as a function.
  * When the mapped collection is written out (`Some`, `List`, `Set`, `Vector`, `Seq` of literals, or `Nil`/`None`),
  * the construction moves inside it: `Some(Year(2014))`, `List(AuthorName("A"), AuthorName("B"))`, `Nil`. Any other
  * receiver (a parsed field, a decoder) is left for a named factory written by hand.
  */
class ConstructInside extends SemanticRule("ConstructInside") {

  val ironValue = "io/github/iltotore/iron/"
  val written = Set("Some", "List", "Set", "Vector", "Seq")
  val empty = Set("Nil", "None")

  def isLiteral(t: Term): Boolean = t match {
    case _: Lit.Null | _: Lit.Unit => false
    case _: Lit => true
    case u: Term.ApplyUnary => u.op.value == "-" && u.arg.is[Lit]
    case _ => false
  }

  override def fix(implicit doc: SemanticDocument): Patch = {
    def constructor(t: Term): Option[String] = t match {
      case Term.Select(q, n) if n.value == "apply" && n.symbol.value.startsWith(ironValue) => Some(q.syntax)
      case _ => None
    }
    def mapped(a: Term.Apply): Option[(Term, String)] = (a.fun, a.argClause.values) match {
      case (Term.Select(recv, m), List(f)) if m.value == "map" => constructor(f).map(recv -> _)
      case _ => None
    }
    doc.tree.collect {
      case a: Term.Apply if mapped(a).nonEmpty =>
        val (recv, x) = mapped(a).get
        recv match {
          case n: Term.Name if empty(n.value) => Patch.replaceTree(a, n.value)
          case Term.Apply(c: Term.Name, args) if written(c.value) && args.values.forall(isLiteral) =>
            Patch.replaceTree(a, s"${c.value}(${args.values.map(v => s"$x(${v.syntax})").mkString(", ")})")
          case _ => Patch.empty
        }
    }.asPatch
  }
}
