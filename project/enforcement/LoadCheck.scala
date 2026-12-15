package histmersion.enforcement

import java.nio.file.{Files, Path}
import sbt.*
import sbt.Keys.*
import sbt.Def.join
import sbt.internal.util.FilePosition
import scala.jdk.CollectionConverters.*

object LoadCheck {
  val enforcementDirectory: String = "project/enforcement/"

  val compilerFlags = taskKey[Seq[(String, Seq[String], Seq[String])]]("Check generated compiler flags")

  val settings: Seq[Setting[?]] = Seq(
    compilerFlags := Architecture.parts
      .flatMap { part =>
        Seq(Compile, Test).map { configuration =>
          Def.task {
            (
              s"${part.id}/${configuration.name}",
              HistmersionBuild.expectedFlags(part, configuration),
              (LocalProject(part.id) / configuration / scalacOptions).value
            )
          }
        }
      }
      .join
      .value
  )

  def verified(state: State): State = {
    val extracted = Project.extract(state)
    val structure = extracted.structure
    val base = structure.root.getPath match {
      case null => file(".").getAbsoluteFile.toPath
      case path => file(path).toPath
    }
    val (checked, safety) = pluginSafety(state)
    val found =
      projects(structure) ++ settings(structure, base) ++ metaPlugins(structure, base) ++ files(base) ++ safety
    if found.nonEmpty then {
      throw new MessageOnlyException(
        (found :+ "The build is generated from project/enforcement (rewrite/design/modules.md §4); it cannot be edited by hand.")
          .mkString("\n")
      )
    }
    val (checkedState, flags) = extracted.runTask(LocalRootProject / compilerFlags, checked)
    val flagErrors = flags.flatMap { case (project, expected, actual) =>
      val missing = expected.diff(actual).map(flag => s"[E-GRAPH] $project lost generated compiler flag $flag")
      val unexpected = Option.when(
        actual.contains(SeparationChecking.flag) && !expected.contains(SeparationChecking.flag)
      )(s"[E-GRAPH] $project enables separation checking outside its part policy")
      missing ++ unexpected
    }
    if flagErrors.nonEmpty then throw new MessageOnlyException(flagErrors.mkString("\n"))
    checkedState
  }

  private def pluginSafety(state: State): (State, Seq[String]) =
    Architecture.parts.filter(PluginSafety.applies).foldLeft(state -> Seq.empty[String]) {
      case ((current, errors), part) =>
        Seq(Compile, Test).foldLeft(current -> errors) { case ((before, found), configuration) =>
          val (after, flags) =
            Project.extract(before).runTask(LocalProject(part.id) / configuration / scalacOptions, before)
          val required = Seq(
            "-language:experimental.captureChecking",
            PluginSafety.separation,
            "-Yexplicit-nulls"
          ) ++ (if configuration == Compile then Seq(PluginSafety.safe) else Seq.empty)
          val missing = required
            .filterNot(flags.contains)
            .map(flag => s"[E-GRAPH] ${part.id}/${configuration.name} lost required plugin safety flag $flag") ++ Option
            .when(configuration == Test && flags.contains(PluginSafety.safe))(
              s"[E-GRAPH] ${part.id}/test must allow test infrastructure: safe mode belongs to main sources"
            )
          after -> (found ++ missing)
        }
    }

  private def projects(structure: sbt.internal.BuildStructure): Seq[String] = {
    val expected =
      Architecture.parts
        .map(p =>
          p.id -> (
            p.dependsOn.map(_ -> Option.empty[String]) ++
              Architecture.providedEdges(p).map(_ -> Some("provided")) ++
              Architecture.runtimeEdges(p).map(_ -> Some("runtime->compile")) ++
              Architecture.testEdges(p).map(_ -> Some("test->compile"))
          ).toSet
        )
        .toMap +
        (HistmersionBuild.rootId -> Set.empty[(String, Option[String])])
    val actual = structure.allProjects
      .map(p => p.id -> p.dependencies.map(d => d.project.project -> d.configuration).toSet)
      .toMap
    val unknown = (actual.keySet -- expected.keySet).toSeq.sorted.map(id =>
      s"[E-GRAPH] project $id is not in the architecture table (project/enforcement/Architecture.scala)"
    )
    val missing = (expected.keySet -- actual.keySet).toSeq.sorted.map(id =>
      s"[E-GRAPH] project $id of the architecture table is missing"
    )
    val edges = expected.toSeq.sortBy(_._1).flatMap { case (id, wanted) =>
      actual.get(id).toSeq.flatMap { has =>
        (has -- wanted).toSeq
          .sortBy(_.toString)
          .map(extra => s"[E-GRAPH] $id depends on $extra, which the architecture table does not allow") ++
          (wanted -- has).toSeq.sortBy(_.toString).map(lost => s"[E-GRAPH] $id lost its generated edge to $lost")
      }
    }
    unknown ++ missing ++ edges
  }

  private def relative(base: Path, path: String): Option[String] = {
    val raw = path.stripPrefix("file:")
    val candidate = file(raw).toPath
    val absolute = if candidate.isAbsolute then candidate.normalize else base.resolve(candidate).normalize
    Option.when(absolute.startsWith(base))(base.relativize(absolute).toString.replace('\\', '/'))
  }

  private val mirrorFile = "maven-central-mirror.sbt"
  private val mirrorKeys = Set("externalResolvers", "sbtResolvers")

  def admittedMirrorSetting(path: String, key: String, base: Path): Boolean =
    file(path.stripPrefix("file:")).getName == mirrorFile && relative(base, path).isEmpty && mirrorKeys.contains(key)

  private def settings(structure: sbt.internal.BuildStructure, base: Path): Seq[String] =
    structure.settings.flatMap { setting =>
      setting.pos match {
        case position: FilePosition
            if position.path.endsWith(".sbt") &&
              !admittedMirrorSetting(position.path, setting.key.key.label, base) =>
          Some(s"[E-GRAPH] ${position.path}:${position.startLine} sets ${setting.key.key.label} by hand")
        case _ => None
      }
    }.distinct

  private def metaPlugins(structure: sbt.internal.BuildStructure, base: Path): Seq[String] =
    structure.units.values.toSeq.flatMap { unit =>
      unit.unit.plugins.detected.autoPlugins.flatMap { detected =>
        val location = Option(detected.value.getClass.getProtectionDomain.getCodeSource).map(_.getLocation.getPath)
        val local = location.flatMap(relative(base, _)).isDefined
        Option.when(local && !detected.name.startsWith("histmersion.enforcement."))(
          s"[E-GRAPH] ${detected.name} is an sbt plugin defined in the build outside project/enforcement"
        )
      }
    }

  private def walk(directory: Path): Seq[Path] =
    if !Files.isDirectory(directory) then Seq.empty
    else {
      val stream = Files.walk(directory)
      try stream.iterator.asScala.filter(Files.isRegularFile(_)).filterNot(_.toString.contains("/target/")).toSeq
      finally stream.close()
    }

  private def files(base: Path): Seq[String] = {
    val modules = walk(base.resolve("modules"))
    val project = walk(base.resolve("project")).filterNot(_.toString.contains("/project/project/"))
    val buildFiles = (modules ++ project).flatMap { path =>
      val name = path.getFileName.toString
      val rel = base.relativize(path).toString
      if name.endsWith(".sbt") && rel != "project/plugins.sbt" then
        Some(s"[E-GRAPH] $rel: build definitions live in project/enforcement only")
      else if name.endsWith(".java") && !rel.startsWith("project/") then
        Some(
          s"[E-GRAPH] $rel: Java sources are not compiled (rewrite/enforcement.md §3: every source passes the rules plugin)"
        )
      else if name.endsWith(".scala") && rel.startsWith("project/") && !rel.startsWith(enforcementDirectory) then
        Some(s"[E-GRAPH] $rel: build code lives in project/enforcement only")
      else None
    }
    val migrations = modules
      .filter(path => path.toString.contains("/src/main/resources/db/migration/") && path.toString.endsWith(".sql"))
      .flatMap { path =>
        val rel = base.relativize(path).toString
        val owner = Architecture.parts.find(p => rel.startsWith(p.directory + "/src/")).map(_.id)
        owner match {
          case Some(id) => Seq(id -> path)
          case None     => Seq("(no project)" -> path)
        }
      }
    val unowned = migrations.collect { case ("(no project)", path) =>
      s"[E-MIG] ${base.relativize(path)} belongs to no project"
    }
    buildFiles ++ unowned ++ Migrations.violations(
      migrations.filterNot(_._1 == "(no project)") ++ Canary.extraMigrations()
    )
  }
}
