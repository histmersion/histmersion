import scalafix.v1._
import scala.meta._

class TypedTestDb extends SyntacticRule("TypedTestDb") {

  private def same(t: Tree, template: String): Boolean =
    dialects.Scala3(template).parse[Term].toOption.exists(_.structure == t.structure)

  private def isDbConfig(i: Importee): Boolean = i match {
    case Importee.Name(n) => n.value == "DbConfig"
    case _ => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val tree = doc.tree
    def testDbOf(t: Tree): Option[Defn.Val] = t.parent match {
      case Some(tmpl: Template) =>
        tmpl.body.stats.collectFirst { case v: Defn.Val if v.pats.map(_.syntax) == List("testDb") => v }
          .orElse(testDbOf(tmpl))
      case Some(p) => testDbOf(p)
      case None => None
    }
    val aliased = (t: Tree) => testDbOf(t).exists(v => same(v.rhs, "TestDb.url"))
    val sites = tree.collect {
      case a: Term.Apply if same(a, "DbConfig.Url(TestDb.url.get)") || (same(a, "DbConfig.Url(testDb.get)") && aliased(a)) => a
    }
    if (sites.isEmpty) Patch.empty
    else {
      val inside = (t: Tree) => sites.exists(s => t.pos.start >= s.pos.start && t.pos.end <= s.pos.end)
      val dbConfigLeft = tree.collect {
        case n: Term.Name if n.value == "DbConfig" && !inside(n) => n
        case n: Type.Name if n.value == "DbConfig" => n
      }.nonEmpty
      val imports =
        if (dbConfigLeft) Patch.empty
        else tree.collect { case i: Importer => i.importees.filter(isDbConfig).map(Patch.removeImportee).asPatch }.asPatch
      sites.map(s => Patch.replaceTree(s, "TestDb.dbUrl.get")).asPatch + imports
    }
  }
}
