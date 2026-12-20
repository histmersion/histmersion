package histmersion.enforcement

import sbt.*
import sbt.Keys.*
import sbt.Def.join

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

object PluginRepository {
  val pluginRepo = taskKey[File]("Stage next's Maven repository and offline plugin toolchain")
  val pluginPlatformCheck = taskKey[Unit]("Reject drift between the plugin platform and shipped libraries")
  val pluginRepositoryTest = taskKey[Unit]("Test repository contracts and checksums")

  final case class Coordinate(group: String, artifact: String, revision: String) {
    def key: String = s"$group:$artifact"
    def line: String = s"$key:$revision"
    def path: String = s"${group.replace('.', '/')}/$artifact/$revision/$artifact-$revision"
  }

  def contract(lines: Seq[String]): Seq[Coordinate] = {
    val parsed = lines
      .filter(_.trim.nonEmpty)
      .map(_.trim.split(':').toList match {
        case List(group, artifact, revision) if Seq(group, artifact, revision).forall(_.matches("[A-Za-z0-9_.+-]+")) =>
          Coordinate(group, artifact, revision)
        case _ => throw new IllegalArgumentException("plugin platform: expected group:artifact:version")
      })
    require(parsed.nonEmpty, "plugin platform: empty contract")
    require(parsed.map(_.key).distinct.size == parsed.size, "plugin platform: duplicate library")
    parsed
  }

  def checked(expected: Seq[Coordinate], shipped: Seq[Coordinate]): Unit = {
    val differences = expected.filterNot(shipped.contains)
    require(differences.isEmpty, s"plugin platform drift: ${differences.map(_.line).mkString(", ")}")
    require(
      shipped.groupBy(_.key).forall((_, entries) => entries.map(_.revision).distinct.size == 1),
      "plugin platform: conflicting shipped versions"
    )
  }

  def pom(coordinate: Coordinate, libraries: Seq[Coordinate]): String = {
    def dependency(library: Coordinate): String =
      s"<dependency><groupId>${library.group}</groupId><artifactId>${library.artifact}</artifactId>" +
        s"<version>${library.revision}</version></dependency>"
    s"""<?xml version="1.0" encoding="UTF-8"?>
       |<project xmlns="http://maven.apache.org/POM/4.0.0">
       |<modelVersion>4.0.0</modelVersion><groupId>${coordinate.group}</groupId>
       |<artifactId>${coordinate.artifact}</artifactId><version>${coordinate.revision}</version>
       |<packaging>pom</packaging><description>The libraries shipped by Histmersion for plugins</description>
       |<licenses><license><name>AGPL-3.0-or-later</name><url>https://www.gnu.org/licenses/agpl-3.0.html</url></license></licenses>
       |<dependencies>${libraries.sortBy(_.key).map(dependency).mkString}</dependencies>
       |</project>
       |""".stripMargin
  }

  def checksum(bytes: Array[Byte], algorithm: String): String =
    MessageDigest.getInstance(algorithm).digest(bytes).map(byte => f"${byte & 0xff}%02x").mkString

  def seal(file: File): Unit =
    Seq("sha256" -> "SHA-256", "sha1" -> "SHA-1", "md5" -> "MD5").foreach { case (suffix, algorithm) =>
      IO.write(new File(file.getPath + "." + suffix), checksum(IO.readBytes(file), algorithm) + "\n")
    }

  private def closure(pending: List[String], seen: Set[String]): Set[String] = pending match {
    case Nil                                 => seen
    case head :: tail if seen.contains(head) => closure(tail, seen)
    case head :: tail                        =>
      val part = Architecture.part(head)
      closure((part.dependsOn ++ Architecture.providedEdges(part)).toList ++ tail, seen + head)
  }

  private val published = closure(List("plugin-api", "plugin-testkit"), Set.empty).toSeq.sorted

  private val artifacts = published.map { id =>
    val project = LocalProject(id)
    Def.task {
      val converter = fileConverter.value
      val identity = (project / projectID).value
      val name = (project / moduleName).value + "_" + (project / scalaBinaryVersion).value
      val coordinate = Coordinate(identity.organization, name, identity.revision)
      Seq(
        converter.toPath((project / makePom).value).toFile -> (coordinate.path + ".pom"),
        converter.toPath((project / Compile / packageBin).value).toFile -> (coordinate.path + ".jar"),
        converter.toPath((project / Compile / packageSrc).value).toFile -> (coordinate.path + "-sources.jar")
      )
    }
  }.join

  private def shipped(report: UpdateReport): Seq[Coordinate] =
    report
      .configuration(ConfigRef("runtime"))
      .toSeq
      .flatMap(_.modules)
      .filterNot(_.evicted)
      .map(module => Coordinate(module.module.organization, module.module.name, module.module.revision))

  val server: Seq[Setting[?]] = Seq(
    pluginRepositoryTest := Def.uncached(PluginRepositoryChecks.run()),
    pluginPlatformCheck := Def.uncached {
      checked(
        contract(IO.readLines((ThisBuild / baseDirectory).value / "modules/plugin-api/plugin-platform.txt")),
        shipped((Runtime / update).value)
      )
    },
    pluginRepo := Def.uncached {
      pluginPlatformCheck.value
      pluginRepositoryTest.value
      val converter = fileConverter.value
      val own = artifacts.value.flatten
      val runtime = (LocalProject("plugin-testkit") / Runtime / fullClasspathAsJars).value
        .map(entry => converter.toPath(entry.data).toFile)
      val testing = (LocalProject("plugin-testkit") / Test / externalDependencyClasspath).value
        .map(entry => converter.toPath(entry.data).toFile)
      val snapshots = Seq((LocalProject("plugin-testkit") / Runtime / update).value, (Runtime / update).value)
        .flatMap(_.configuration(ConfigRef("runtime")).toSeq.flatMap(_.modules))
        .filterNot(_.evicted)
        .filterNot(_.module.organization == "com.histmersion")
        .filter(_.module.revision.endsWith("-SNAPSHOT"))
        .groupBy(module => (module.module.organization, module.module.name, module.module.revision))
        .values
        .map(_.head)
        .toSeq
      val compiler = scalaInstance.value.allJars.toSeq
      val out = (ThisBuild / baseDirectory).value / "target/bundle/plugin-repository"
      require(
        Seq(out, out.getParentFile, out.getParentFile.getParentFile)
          .forall(directory => !java.nio.file.Files.isSymbolicLink(directory.toPath)),
        "plugin repository: symlink destination or staging parent"
      )
      IO.delete(out)
      try {
        own.foreach { case (source, relative) => IO.copyFile(source, out / "maven" / relative) }
        snapshots.foreach { module =>
          val coordinate = Coordinate(module.module.organization, module.module.name, module.module.revision)
          val jar = module.artifacts
            .collectFirst { case (artifact, file) if artifact.extension == "jar" => file }
            .getOrElse(sys.error(s"plugin repository: missing snapshot jar ${coordinate.line}"))
          val descriptor = jar.getParentFile / (jar.getName.stripSuffix(".jar") + ".pom")
          require(descriptor.isFile, s"plugin repository: missing snapshot POM ${coordinate.line}")
          IO.copyFile(jar, out / "maven" / (coordinate.path + ".jar"))
          IO.copyFile(descriptor, out / "maven" / (coordinate.path + ".pom"))
        }
        val api = (LocalProject("plugin-api") / projectID).value
        val platform = Coordinate(api.organization, "histmersion-plugin-platform_3", api.revision)
        val libraries =
          contract(IO.readLines((ThisBuild / baseDirectory).value / "modules/plugin-api/plugin-platform.txt"))
        IO.write(out / "maven" / (platform.path + ".pom"), pom(platform, libraries))
        def tools(name: String, jars: Seq[File]): Unit = {
          val paths = jars.distinct.map { jar =>
            val relative = own.find(_._1 == jar).map(entry => "maven/" + entry._2).getOrElse {
              val relative = s"tools/lib/${checksum(IO.readBytes(jar), "SHA-256")}-${jar.getName}"
              IO.copyFile(jar, out / relative)
              relative
            }
            relative
          }
          IO.writeLines(out / "tools" / (name + ".txt"), paths)
        }
        tools("compiler", compiler)
        tools("test", runtime ++ testing)
        val cliRuntime = (LocalProject("cli") / Runtime / fullClasspathAsJars).value
          .map(entry => converter.toPath(entry.data).toFile)
        tools("cli", cliRuntime)
        val apiRuntime = (LocalProject("plugin-api") / Runtime / fullClasspathAsJars).value
          .map(entry => converter.toPath(entry.data).toFile)
        tools("api", apiRuntime)
        val templateFlags = Flags
          .common(Architecture.part("plugins-vaults"))
          .filterNot(flag => flag.startsWith("-Wconf:"))
        IO.writeLines(
          out / "tools/main-options.txt",
          templateFlags ++ PluginSafety.main(Architecture.part("plugins-vaults"))
        )
        IO.writeLines(
          out / "tools/test-options.txt",
          templateFlags ++ PluginSafety.test(Architecture.part("plugins-vaults"))
        )
        IO.writeLines(out / "tools/versions.txt", Seq(Versions.scala, api.revision, Versions.munit))
        (out ** "*").get().filter(_.isFile).foreach(seal)
        val entries = (out ** "*").get().filter(_.isFile).sortBy(_.getPath).map { file =>
          s"${checksum(IO.readBytes(file), "SHA-256")}  ${IO.relativize(out, file).get}"
        }
        IO.writeLines(out / "SHA256SUMS", entries)
        streams.value.log.info(s"plugin repository: ${own.size} build artifacts at $out")
        out
      } catch {
        case error: Exception => IO.delete(out); throw error
      }
    },
    Test / compile := (Test / compile).dependsOn(pluginPlatformCheck).value
  )

  val cli: Seq[Setting[?]] = Seq(
    Compile / resourceGenerators += Def.task {
      Def.uncached {
        val root = (ThisBuild / baseDirectory).value
        val declared = "def ([a-zA-Z]+): \\(Registry\\[".r
          .findAllMatchIn(IO.read(root / "modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Plugin.scala"))
          .map(_.group(1))
          .toSet
        val kinds = IO
          .readLines(baseDirectory.value / "src/main/resources/plugin-templates/kinds.tsv")
          .map(_.split("\t")(1))
          .toSet
        require(declared.nonEmpty && declared == kinds, s"plugin template registry drift: $declared != $kinds")
        val out = (Compile / resourceManaged).value / "plugin-templates/build.txt"
        IO.writeLines(out, Seq(Versions.scala, (LocalProject("plugin-api") / version).value, Versions.munit))
        Seq(out)
      }
    }.taskValue
  )
}
