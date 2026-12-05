package histmersion.enforcement

import sbt.*

object LibraryCheck {
  val checkedConfigurations: Set[String] = Set("compile", "runtime", "test", "provided", "optional", "plugin")

  private val ownModules = Allowed("com.histmersion", ".*")

  private val databaseOrganisations: Set[String] = Set("org.postgresql", "com.zaxxer", "org.flywaydb")

  def resolved(report: UpdateReport): Seq[ModuleID] = resolvedIn(report, checkedConfigurations)

  private def resolvedIn(report: UpdateReport, configurations: Set[String]): Seq[ModuleID] =
    report.configurations
      .filter(c => configurations(c.configuration.name))
      .flatMap(_.modules)
      .filterNot(_.evicted)
      .map(_.module)
      .distinctBy(m => (m.organization, m.name))

  def inherited(part: Part): Seq[Library] = allowedThrough(part.dependsOn)

  def inheritedByTests(part: Part): Seq[Library] = {
    val edges = Architecture.testEdges(part)
    edges.flatMap(id => Architecture.part(id).allowed) ++ allowedThrough(edges)
  }

  private def allowedThrough(edges: Seq[String]): Seq[Library] = {
    def loop(pending: List[String], seen: Set[String]): Set[String] = pending match {
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => loop(tail, seen)
      case head :: tail                        => loop(Architecture.part(head).dependsOn.toList ++ tail, seen + head)
    }
    loop(edges.toList, Set.empty).toSeq.flatMap(id => Architecture.part(id).allowed)
  }

  def violations(part: Part, modules: Seq[ModuleID]): Seq[String] = refusals(part, modules, inherited(part))

  private def refusals(part: Part, modules: Seq[ModuleID], inheritedLibraries: Seq[Library]): Seq[String] = {
    val allowed =
      ownModules +: (part.allowed ++ inheritedLibraries ++ Seq(Libraries.scala, Libraries.tests)).flatMap(_.allowed)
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
    val outsideTests = resolvedIn(report, checkedConfigurations - "test")
    val testsOnly = resolvedIn(report, Set("test")).filterNot(module =>
      outsideTests.exists(kept => kept.organization == module.organization && kept.name == module.name)
    )
    val found =
      violations(part, outsideTests) ++ refusals(part, testsOnly, inherited(part) ++ inheritedByTests(part))
    if found.nonEmpty then throw new MessageOnlyException(found.mkString("\n"))
    report
  }
}
