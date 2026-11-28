import scalafix.v1._
import scala.meta._

class RetargetPlural extends SyntacticRule("RetargetPlural") {

  private val NounBuilders: Set[String] =
    Set("Plural.CountSingular", "Plural.Noun.Singular", "Plural.CountPlural", "Plural.Noun.Plural")

  private val CountBuilders: Set[String] = Set("Plural.CountN", "Plural.Count")

  private val SelectRenames: Map[String, String] =
    (NounBuilders.toList.map(_ -> "Plural.Noun") :+ ("Plural.CountN" -> "Plural.Count")).toMap

  private object Built {
    def unapply(t: Term): Option[(String, Term)] = t match {
      case Term.Apply.After_4_6_0(fun, args) if args.values.size == 1 => Some((fun.syntax, args.values.head))
      case _ => None
    }
  }

  private def operand(t: Term): String = t match {
    case _: Term.Name | _: Term.Select | _: Term.Apply => t.syntax
    case other => s"(${other.syntax})"
  }

  private def count(t: Term): String = t match {
    case Built(fun, arg) if CountBuilders(fun) => arg.syntax
    case other => s"${operand(other)}.value"
  }

  private def noun(t: Term): String = t match {
    case Built(fun, arg) if NounBuilders(fun) => s"Plural.Noun(${arg.syntax})"
    case other => other.syntax
  }

  private object PluralCall {
    def unapply(t: Term): Option[(String, Term, Term, Option[Term])] = t match {
      case Term.Apply.After_4_6_0(Term.Select(Term.Name("Plural"), Term.Name(op @ ("count" | "noun"))), args)
          if args.values.size == 2 || args.values.size == 3 =>
        val vs = args.values
        Some((op, vs.head, vs(1), vs.lift(2)))
      case _ => None
    }
  }

  private def inside(t: Tree, calls: Set[Tree]): Boolean = t.parent match {
    case Some(p) if calls.contains(p) => true
    case Some(p) => inside(p, calls)
    case None => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val path = doc.input match {
      case Input.VirtualFile(p, _) => p
      case Input.File(p, _) => p.toString
      case _ => ""
    }
    if (!path.replace('\\', '/').contains("/com/histmersion/domain/")) Patch.empty
    else {
      val calls = doc.tree.collect { case c @ PluralCall(_, _, _, _) => c }
      val outer = calls.filterNot(c => inside(c, calls.toSet[Tree])).toSet[Tree]
      val callPatches = calls.filter(outer.contains).map { case c @ PluralCall(op, n, singular, plural) =>
        val method = if (op == "count") "counted" else "form"
        val args = (count(n) :: plural.map(noun).toList).mkString(", ")
        Patch.replaceTree(c, s"${noun(singular)}.$method($args)")
      }
      val selectPatches = doc.tree.collect {
        case s: Term.Select if SelectRenames.contains(s.syntax) && !inside(s, outer) =>
          Patch.replaceTree(s, SelectRenames(s.syntax))
      }
      val typePatches = doc.tree.collect {
        case t @ Type.Select(Term.Name("Plural"), Type.Name("Phrase")) => Patch.replaceTree(t, "Plural.Noun")
      }
      val importPatches = doc.tree.collect {
        case i: Importer if i.ref.syntax == "com.histmersion.api" && i.importees.exists {
              case Importee.Name(Name("Plural")) => true
              case _ => false
            } =>
          val plural = i.importees.collect { case n @ Importee.Name(Name("Plural")) => n }
          if (i.importees.size == 1) Patch.replaceTree(i, "com.histmersion.domain.Plural")
          else plural.map(Patch.removeImportee).asPatch + Patch.addGlobalImport(importer"com.histmersion.domain.Plural")
      }
      (callPatches ++ selectPatches ++ typePatches ++ importPatches).asPatch
    }
  }
}
