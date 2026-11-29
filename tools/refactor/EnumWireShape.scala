import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

object EnumWireShape {
  case class Config(skip: List[String] = Nil)
  object Config {
    implicit val surface: generic.Surface[Config] = generic.deriveSurface[Config]
    implicit val decoder: ConfDecoder[Config] = generic.deriveDecoder(Config()).noTypos
  }

  val names: Map[String, String] = Map(
    ".trim.toLowerCase" -> "normalised",
    ".trim.toLowerCase(java.util.Locale.ROOT)" -> "normalised",
    ".trim" -> "trimmed",
    ".toLowerCase" -> "lowered"
  )
  val unwrapped = "^\\(?(\\w+)\\)?\\.value((?:\\.trim|\\.toLowerCase(?:\\(java\\.util\\.Locale\\.ROOT\\))?)*)$".r
  val enumValue = "^\\(?((\\w+)\\.wire|wireOf\\((\\w+)\\))\\)?\\.value$".r
  val baseInit = "Newtype[String,Pure]"
}

class EnumWireShape(config: EnumWireShape.Config) extends SyntacticRule("EnumWireShape") {
  import EnumWireShape._

  def this() = this(EnumWireShape.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("EnumWireShape")(EnumWireShape.Config()).map(new EnumWireShape(_))

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val path = doc.input match {
      case Input.File(p, _) => p.toString
      case Input.VirtualFile(p, _) => p
      case other => other.toString
    }
    if (config.skip.exists(s => path.endsWith(s))) Patch.empty
    else doc.tree.collect { case o: Defn.Object => owner(o) }.asPatch + byName(doc.tree)
  }

  private def same(t: Tree, template: String): Boolean =
    dialects.Scala3(template).parse[Term].toOption.exists(_.structure == t.structure)

  private def isAscii(i: Importee): Boolean = i match {
    case Importee.Name(n) => n.value == "Ascii"
    case _ => false
  }

  private def byName(tree: Tree): Patch = {
    val givens = tree.collect {
      case g: Defn.Given if g.templ.inits.exists(_.tpe.syntax.startsWith("WireEnumValues[")) => g
    }
    val rewritten: List[(Term, String)] = givens.flatMap { g =>
      g.templ.body.stats.collect { case d: Defn.Def => d }.flatMap { d =>
        (d.name.value, params(d)) match {
          case ("wire", List(p)) =>
            val e = p.name.value
            d.body.collect {
              case a: Term.Apply if a.fun.syntax == "WireEnumValues.Wire" && a.argClause.values.size == 1 &&
                  (same(a.argClause.values.head, s"Ascii.lower($e.toString)") ||
                    same(a.argClause.values.head, s"Wire($e.toString.toLowerCase(java.util.Locale.ROOT)).value")) =>
                (a: Term) -> s"WireEnumValues.Wire.ofName($e)"
            }
          case ("fromWire", List(p)) if p.decltpe.exists(_.syntax == "WireEnumValues.Wire") =>
            val s = p.name.value
            d.body.collect {
              case a: Term.Apply if same(a, s"values.find(_.toString.equalsIgnoreCase($s.value))") =>
                (a: Term) -> s"values.find($s.spells(_))"
              case a: Term.Apply if same(a, s"values.find(_.toString.equalsIgnoreCase($s.value.trim))") =>
                (a: Term) -> s"values.find($s.trimmed.spells(_))"
            }
          case _ => Nil
        }
      }
    }
    if (rewritten.isEmpty) Patch.empty
    else {
      val inside = (t: Tree) => rewritten.exists { case (r, _) => t.pos.start >= r.pos.start && t.pos.end <= r.pos.end }
      val asciiLeft = tree.collect { case n: Term.Name if n.value == "Ascii" && !inside(n) => n }.nonEmpty
      val imports =
        if (asciiLeft) Patch.empty
        else
          tree.collect {
            case i: Importer if i.importees.exists(isAscii) =>
              i.importees.filterNot(isAscii) match {
                case List(only: Importee.Name) => Patch.replaceTree(i, s"${i.ref.syntax}.${only.syntax}")
                case Nil => Patch.empty
                case _ => i.importees.filter(isAscii).map(Patch.removeImportee).asPatch
              }
          }.asPatch
      rewritten.map { case (t, text) => Patch.replaceTree(t, text) }.asPatch + imports
    }
  }

  private def isWire(o: Defn.Object): Boolean =
    o.name.value == "Wire" && o.templ.inits.exists(i => i.syntax.replaceAll("\\s", "") == baseInit)

  private def params(d: Defn.Def): List[Term.Param] = d.paramClauseGroups.flatMap(_.paramClauses).flatMap(_.values)

  private def existingOps(wire: Defn.Object): Map[String, String] = wire.templ.body.stats.collect {
    case g: Defn.ExtensionGroup => g.body match {
      case d: Defn.Def => List(d)
      case b: Term.Block => b.stats.collect { case d: Defn.Def => d }
      case _ => Nil
    }
  }.flatten.map(d => d.name.value -> d.body.syntax).toMap

  private def opBody(chain: String): String = s"Wire(wire.value$chain)"

  private def rewrites(d: Defn.Def, param: String): List[(Term.Apply, String)] = d.body.collect {
    case a: Term.Apply if a.fun.syntax == "Wire" && a.argClause.values.size == 1 =>
      a.argClause.values.head.syntax match {
        case unwrapped(p, chain) if p == param && (chain.isEmpty || names.contains(chain)) => Some(a -> chain)
        case _ => None
      }
  }.flatten

  private def owner(o: Defn.Object)(implicit doc: SyntacticDocument): Patch = {
    val stats = o.templ.body.stats
    val wireObject = stats.collectFirst { case w: Defn.Object if isWire(w) => w }
    val given = stats.collectFirst {
      case g: Defn.Given if g.templ.inits.exists(_.tpe.syntax.startsWith("WireEnumValues[")) => g
    }
    (wireObject, given) match {
      case (Some(wire), Some(g)) =>
        val entity = g.templ.inits.map(_.tpe.syntax).collectFirst {
          case t if t.startsWith("WireEnumValues[") => t.stripPrefix("WireEnumValues[").stripSuffix("]")
        }.get
        val givenDefs = g.templ.body.stats.collect { case d: Defn.Def => d }
        val fromWires: List[(Term.Apply, String, String)] = givenDefs.filter(_.name.value == "fromWire").flatMap { d =>
          params(d) match {
            case List(p) if p.decltpe.exists(_.syntax == "WireEnumValues.Wire") =>
              rewrites(d, p.name.value).map { case (a, c) => (a, p.name.value, c) }
            case _ => Nil
          }
        }
        val owned: List[(Term.Apply, String, String)] = stats.collect {
          case d: Defn.Def => d
        }.flatMap { d =>
          params(d) match {
            case List(p) if p.decltpe.exists(_.syntax == "Wire") => rewrites(d, p.name.value).map { case (a, c) => (a, p.name.value, c) }
            case _ => Nil
          }
        }.filter(_._3.nonEmpty)
        val bridges: List[(Term.Apply, String)] = givenDefs.filter(_.name.value == "wire").flatMap { d =>
          val param = params(d).headOption.map(_.name.value)
          d.body.collect {
            case a: Term.Apply if a.fun.syntax == "WireEnumValues.Wire" && a.argClause.values.size == 1 =>
              a.argClause.values.head.syntax match {
                case enumValue(inner, viaWire, viaOf) if param.contains(Option(viaWire).getOrElse(viaOf)) => Some(a -> inner)
                case _ => None
              }
          }.flatten
        }
        val existing = existingOps(wire)
        val chains = (fromWires.map(_._3) ++ owned.map(_._3)).filter(_.nonEmpty).distinct
        val clash = chains.map(names).distinct.size != chains.size ||
          chains.exists(c => existing.get(names(c)).exists(_ != opBody(c)))
        if (clash || (fromWires.isEmpty && owned.isEmpty && bridges.isEmpty)) Patch.empty
        else {
          val indent = " " * (wire.pos.startColumn + 2)
          val added = chains.filterNot(c => existing.contains(names(c)))
            .map(c => s"${indent}extension (wire: Wire) def ${names(c)}: Wire = ${opBody(c)}")
          val mixinText = if (fromWires.isEmpty) "" else s", EnumWire[$entity]"
          val base = wire.templ.inits.find(_.syntax.replaceAll("\\s", "") == baseInit).get
          val shapePatch = wire.templ.body.stats.lastOption match {
            case Some(last) =>
              (if (mixinText.isEmpty) Patch.empty else Patch.addRight(base, mixinText)) +
                (if (added.isEmpty) Patch.empty else Patch.addRight(last, "\n" + added.mkString("\n")))
            case None =>
              val text = mixinText + (if (added.isEmpty) "" else ":\n" + added.mkString("\n"))
              if (text.isEmpty) Patch.empty else Patch.addRight(base, text)
          }
          val op = (c: String) => if (c.isEmpty) "" else "." + names(c)
          shapePatch +
            fromWires.map { case (a, p, c) => Patch.replaceTree(a, s"Wire.of($p)${op(c)}") }.asPatch +
            owned.map { case (a, p, c) => Patch.replaceTree(a, s"$p${op(c)}") }.asPatch +
            bridges.map { case (a, inner) => Patch.replaceTree(a, s"WireEnumValues.Wire.of($inner)") }.asPatch
        }
      case _ => Patch.empty
    }
  }
}
