package histmersion.enforcement

import sbt.*

object LibraryCheck {
  val checkedConfigurations: Set[String] = Set("compile", "runtime", "test", "provided", "optional", "plugin")

  private val ownModules = Allowed("com.histmersion", ".*")

  private val databaseOrganisations: Set[String] = Set("org.postgresql", "com.zaxxer", "org.flywaydb")

  def resolved(report: UpdateReport): Seq[ModuleID] =
    report.configurations
      .filter(c => checkedConfigurations(c.configuration.name))
      .flatMap(_.modules)
      .filterNot(_.evicted)
      .map(_.module)
      .distinctBy(m => (m.organization, m.name))

  def inherited(part: Part): Seq[Library] = {
    def loop(pending: List[String], seen: Set[String]): Set[String] = pending match {
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => loop(tail, seen)
      case head :: tail                        => loop(Architecture.part(head).dependsOn.toList ++ tail, seen + head)
    }
    loop(part.dependsOn.toList, Set.empty).toSeq.flatMap(id => Architecture.part(id).allowed)
  }

  def violations(part: Part, modules: Seq[ModuleID]): Seq[String] = {
    val allowed =
      ownModules +: (part.allowed ++ inherited(part) ++ Seq(Libraries.scala, Libraries.tests)).flatMap(_.allowed)
    modules.flatMap { module =>
      Alternatives.refusal(module) match {
        case None if Architecture.databaseFree.contains(part.id) && databaseOrganisations(module.organization) =>
          Some(
            s"[E-LIB] ${part.id} resolves ${module.organization}:${module.name}: the CLI never reaches the database (rewrite/design/modules.md §5)"
          )
        case Some(alternative) =>
          Some(
            s"[E-ALTERNATIVE] ${part.id} resolves ${module.organization}:${module.name}: use ${alternative.insteadUse} (rewrite/design/dependencies.md §4)"
          )
        case None if !allowed.exists(_.admits(module)) =>
          Some(
            s"[E-LIB] ${part.id} may not depend on ${module.organization}:${module.name} (part ${part.kind.id} allows: ${part.allowed.map(_.name).distinct.mkString(", ")}) (rewrite/design/modules.md §5)"
          )
        case None => None
      }
    }
  }

  def verified(part: Part, report: UpdateReport): UpdateReport = {
    val found = violations(part, resolved(report))
    if found.nonEmpty then throw new MessageOnlyException(found.mkString("\n"))
    report
  }
}
