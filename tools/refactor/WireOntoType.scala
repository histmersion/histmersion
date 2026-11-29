import scalafix.v1._
import scala.meta._
import metaconfig.{ConfDecoder, Configured, generic}

/** G1/G2 batch 6, cluster A: a wire enum's object holds `object Wire extends Newtype[String, Pure]`, a
  * `def parse(s: Wire) = values.find(_.wire == Wire((s).value.trim.toLowerCase))` and a `given WireEnumValues[E]` whose
  * `def wire(e: E) = WireEnumValues.Wire((e.wire).value)`. The two operations go on the enum's own Wire companion
  * (`extension (wire: Wire) def normalised: Wire`, `def enumWire: WireEnumValues.Wire`), where `.value` is the type's
  * own, and the sites call them. Only a Wire object without a body of its own is extended; `skip` lists files left
  * alone (another lane reshapes them).
  */
object WireOntoType {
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
  val normalising = "^\\(?(\\w+)\\)?\\.value((?:\\.trim|\\.toLowerCase(?:\\(java\\.util\\.Locale\\.ROOT\\))?)+)$".r
  val bridging = "^\\(?(\\w+)\\.wire\\)?\\.value$".r
}

class WireOntoType(config: WireOntoType.Config) extends SyntacticRule("WireOntoType") {
  import WireOntoType._

  def this() = this(WireOntoType.Config())

  override def withConfiguration(c: Configuration): Configured[Rule] =
    c.conf.getOrElse("WireOntoType")(WireOntoType.Config()).map(new WireOntoType(_))

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val path = doc.input match {
      case Input.File(p, _) => p.toString
      case Input.VirtualFile(p, _) => p
      case other => other.toString
    }
    if (config.skip.exists(s => path.endsWith(s))) Patch.empty
    else doc.tree.collect { case o: Defn.Object => owner(o) }.asPatch
  }

  private def isPlainWire(o: Defn.Object): Boolean =
    o.name.value == "Wire" && o.templ.body.stats.isEmpty &&
      o.templ.inits.exists(i => i.syntax.replaceAll("\\s", "") == "Newtype[String,Pure]")

  private def onlyWireParam(d: Defn.Def): Boolean = d.paramClauseGroups.flatMap(_.paramClauses).flatMap(_.values) match {
    case List(p) => p.decltpe.exists(_.syntax == "Wire")
    case _ => false
  }

  private def owner(o: Defn.Object)(implicit doc: SyntacticDocument): Patch = {
    val stats = o.templ.body.stats
    stats.collectFirst { case w: Defn.Object if isPlainWire(w) => w } match {
      case None => Patch.empty
      case Some(wire) =>
        val parses: List[(Term.Apply, String)] = stats.collect {
          case d: Defn.Def if d.name.value == "parse" && onlyWireParam(d) =>
            val param = d.paramClauseGroups.head.paramClauses.head.values.head.name.value
            d.body.collect {
              case a: Term.Apply if a.fun.syntax == "Wire" && a.argClause.values.size == 1 =>
                a.argClause.values.head.syntax match {
                  case normalising(p, chain) if p == param && names.contains(chain) => Some(a -> chain)
                  case _ => None
                }
            }.flatten
        }.flatten
        val bridges: List[(Term.Apply, String)] = stats.collect {
          case g: Defn.Given if g.templ.inits.exists(_.tpe.syntax.startsWith("WireEnumValues[")) => g.templ.body.stats
        }.flatten.collect {
          case d: Defn.Def if d.name.value == "wire" =>
            d.body.collect {
              case a: Term.Apply if a.fun.syntax == "WireEnumValues.Wire" && a.argClause.values.size == 1 =>
                a.argClause.values.head.syntax match {
                  case bridging(e) => Some(a -> e)
                  case _ => None
                }
            }.flatten
        }.flatten
        val chains = parses.map(_._2).distinct
        if ((parses.isEmpty && bridges.isEmpty) || chains.map(names).distinct.size != chains.size) Patch.empty
        else {
          val indent = " " * (wire.pos.startColumn + 2)
          val ops = chains.map(c => s"${indent}extension (wire: Wire) def ${names(c)}: Wire = Wire(wire.value$c)") ++
            (if (bridges.nonEmpty) List(s"${indent}extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)") else Nil)
          Patch.addRight(wire, ":\n" + ops.mkString("\n")) +
            parses.map { case (a, c) =>
              val p = a.argClause.values.head.syntax match { case normalising(n, _) => n; case other => other }
              Patch.replaceTree(a, s"$p.${names(c)}")
            }.asPatch +
            bridges.map { case (a, e) => Patch.replaceTree(a, s"$e.wire.enumWire") }.asPatch
        }
    }
  }
}
