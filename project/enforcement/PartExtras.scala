package histmersion.enforcement

import sbt.*
import sbt.Keys.*
import sbt.Def.join

object PartExtras {
  private def inspectedParts = Architecture.testEdges(Architecture.part("architecture")).map(Architecture.part)

  private def architectureClasspath = inspectedParts.map { part =>
    Def.task((LocalProject(part.id) / Test / fullClasspath).value)
  }.join

  private def architectureProducts = inspectedParts.flatMap { part =>
    Seq(Compile, Test).map { configuration =>
      Def.task {
        val inputs = (LocalProject(part.id) / configuration / sources).value
        val directory = (LocalProject(part.id) / configuration / classDirectory).value
        if inputs.isEmpty then Seq.empty[String]
        else Seq(Seq(part.id, configuration.name, directory.getAbsolutePath).mkString("\t"))
      }
    }
  }.join

  private def rulesJar: Def.Initialize[Task[String]] = Def.task {
    val jar = (LocalProject(HistmersionBuild.rulesProject) / Compile / packageBin).value
    fileConverter.value.toPath(jar).toString
  }

  private def stainlessLibrary: Def.Initialize[Task[String]] = Def.task {
    val jar = (LocalProject(Verification.libraryProjectId) / Compile / packageBin).value
    fileConverter.value.toPath(jar).toString
  }

  private def testClasspath: Def.Initialize[Task[String]] = Def.task {
    val converter = fileConverter.value
    (Test / fullClasspath).value
      .map(entry => converter.toPath(entry.data).toString)
      .mkString(java.io.File.pathSeparator)
  }

  def partsTable: String =
    Architecture.parts
      .filter(_.rulesPlugin)
      .flatMap(part =>
        Seq(
          (Seq(part.id) ++ Flags.main(part)).mkString("\t"),
          (Seq(s"${part.id}-test") ++ Flags.test(part)).mkString("\t")
        )
      )
      .mkString("", "\n", "\n")

  def lowerVerifiedParts(part: Part): Seq[String] = {
    def loop(pending: List[String], seen: Set[String]): Set[String] = pending match {
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => loop(tail, seen)
      case head :: tail                        => loop(Architecture.part(head).dependsOn.toList ++ tail, seen + head)
    }
    loop(part.dependsOn.toList, Set.empty).toSeq.sorted.filter(id => Architecture.part(id).kind == PartKind.Verified)
  }

  def layer(part: Part): String = part.id.stripSuffix("-js") match {
    case "domain-kernel" => PartKind.Model.id
    case "wire-kernel"   => PartKind.Wire.id
    case _               => part.kind.id
  }

  def sourceLayout(root: File): String = layout(root, "main")

  def testLayout(root: File): String = layout(root, "test")

  private def layout(root: File, configuration: String): String =
    Architecture.parts
      .map { part =>
        val origin = root / part.sharedSources.getOrElse(part.directory)
        val platform = if part.platform == Target.JS then "scalajs" else "scalajvm"
        val roots =
          Seq(origin / "src" / configuration / "scala", origin / "src" / configuration / platform)
            .map(_.getAbsolutePath)
        (Seq(part.id, layer(part)) ++ roots).mkString("\t")
      }
      .mkString("", "\n", "\n")

  private def serverTests(part: Part): Seq[Setting[?]] =
    TestDatabase.settings ++ Architecture.testSupport(part).flatMap(TestDatabase.sharedWith)

  def settings(part: Part): Seq[Setting[?]] = part.id match {
    case "plugin-api"     => Seq(moduleName := "histmersion-plugin-api")
    case "plugin-testkit" => TestkitApi.settings ++ Seq(moduleName := "histmersion-plugin-testkit")
    case "architecture"   =>
      Seq(
        Test / parallelExecution := false,
        Test / fullClasspath ++= Def.uncached(architectureClasspath.value.flatten.distinct),
        Test / resourceGenerators += Def.task {
          val out = (Test / resourceManaged).value / "histmersion" / "source-layout.tsv"
          IO.write(out, sourceLayout((ThisBuild / baseDirectory).value))
          val tests = (Test / resourceManaged).value / "histmersion" / "test-layout.tsv"
          IO.write(tests, testLayout((ThisBuild / baseDirectory).value))
          val flags = (Test / resourceManaged).value / "histmersion" / "parts.tsv"
          IO.write(flags, partsTable)
          val edges = (Test / resourceManaged).value / "histmersion" / "project-edges.tsv"
          IO.write(
            edges,
            Architecture.parts
              .flatMap { p =>
                Seq(Seq(p.id, p.kind.id, "part", p.id).mkString("\t")) ++
                  p.dependsOn.map(id => Seq(p.id, p.kind.id, "compile", id).mkString("\t")) ++
                  Architecture.runtimeEdges(p).map(id => Seq(p.id, p.kind.id, "runtime", id).mkString("\t")) ++
                  Architecture.providedEdges(p).map(id => Seq(p.id, p.kind.id, "provided", id).mkString("\t")) ++
                  Architecture.testSupport(p).map(id => Seq(p.id, p.kind.id, "test-support", id).mkString("\t")) ++
                  (if p.id == "architecture" then Seq.empty
                   else Architecture.testEdges(p).map(id => Seq(p.id, p.kind.id, "test", id).mkString("\t")))
              }
              .mkString("", "\n", "\n")
          )
          val libraries = (Test / resourceManaged).value / "histmersion" / "plugin-libraries.tsv"
          IO.write(
            libraries,
            Architecture.plugins
              .filter(p => p.kind == PartKind.Plugin || p.kind == PartKind.Upstream)
              .flatMap { p =>
                p.libraries.map(library => Seq(p.id, "dependency", library.name).mkString("\t")) ++
                  p.allowed.map(library => Seq(p.id, "allowed", library.name).mkString("\t")) ++
                  Architecture.providedEdges(p).map(id => Seq(p.id, "provided", id).mkString("\t"))
              }
              .mkString("", "\n", "\n")
          )
          val products = (Test / resourceManaged).value / "histmersion" / "tasty-products.tsv"
          val root = Seq("histmersion", "root", (ThisBuild / baseDirectory).value.getAbsolutePath).mkString("\t")
          IO.write(products, (root +: architectureProducts.value.flatten).mkString("", "\n", "\n"))
          Seq(out, tests, flags, edges, libraries, products)
        }.taskValue
      )
    case "util-database-infra"   => TestDatabase.settings ++ MigrationIndex.settings
    case "automation-infra"      => AgentDefinitionIndex.settings
    case "util-jobs-infra"       => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "util-identity-infra"   => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "personal-infra"        => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "catalogue-infra"       => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "library-infra"         => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "catalogue-infra"       => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "research-infra"        => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "media-infra"           => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case "util-data-infra"       => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
    case Architecture.serverRoot =>
      NativeImage.settings("histmersion-server", "com.histmersion.server.histmersionServer") ++
        PluginRepository.server ++ RelinkKit.settings("com.histmersion.server.histmersionServer") ++
        Libraries.apispecSchemes ++ WebAssets.server ++ serverTests(part)
    case _ if part.area == Architecture.serverArea => serverTests(part)
    case "wire-kernel" | "wire-kernel-js"          => Stylesheet.generator(Stylesheet.wirePackage)
    case WebAssets.webProject                      => WebAssets.page
    case "cli" => NativeImage.settings("histmersion", "com.histmersion.cli.histmersionCli") ++ PluginRepository.cli
    case Verification.libraryProjectId       => Verification.librarySettings
    case _ if part.kind == PartKind.Verified => Verification.verifiedSettings(lowerVerifiedParts(part))
    case HistmersionBuild.rulesProject       =>
      Seq(
        Test / javaOptions ++= Seq(
          s"-Dhistmersion.rules.plugin=${rulesJar.value}",
          s"-Dhistmersion.classpath=${testClasspath.value}",
          s"-Dhistmersion.stainless=${stainlessLibrary.value}"
        )
      )
    case "enforcement-canaries" =>
      Seq(
        Test / resourceGenerators += Def.task {
          val converter = fileConverter.value
          val dependencies = (Test / dependencyClasspath).value.map(entry => converter.toPath(entry.data).toString)
          val inputs = (Test / resourceManaged).value / "histmersion" / "canary-inputs.tsv"
          IO.write(
            inputs,
            Seq(
              s"plugin\t${rulesJar.value}",
              s"classpath\t${dependencies.mkString(java.io.File.pathSeparator)}",
              s"stainless\t${stainlessLibrary.value}",
              s"canaries\t${(baseDirectory.value / "canaries").getAbsolutePath}"
            ).mkString("", "\n", "\n")
          )
          val out = (Test / resourceManaged).value / "histmersion" / "parts.tsv"
          IO.write(out, partsTable)
          val rules = (Test / resourceManaged).value / "histmersion" / "build-rules.txt"
          IO.write(rules, BuildRules.ids.mkString("", "\n", "\n"))
          Seq(out, rules, inputs)
        }.taskValue
      ) ++ Verification.canarySettings
    case _ if part.kind == PartKind.Plugin           => PluginScan.settings ++ PluginRecordings.settings
    case _ if PluginScan.scanned.contains(part.kind) => PluginScan.settings
    case _                                           => Seq.empty
  }
}
