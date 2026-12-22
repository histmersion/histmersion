import scala.sys.process.*

val upstreamRevision = "9b036bcd25915ac26b684413b2a61b3c133963f6"
val compilerPin = "3.10.2-RC1-bin-20261015-88be2f5-NIGHTLY"
val circePin = "0.14.17"
val prepare = taskKey[File]("Check the separately fetched TACIT source pin")
val bundle = taskKey[Unit]("Build the two isolated spike jars")
val policyTest = taskKey[Unit]("Check the role/starter policy intersection")

ThisBuild / scalaVersion := compilerPin
ThisBuild / resolvers += Resolver.scalaNightlyRepository
ThisBuild / version := "s14"

prepare := Def.uncached {
  val source = baseDirectory.value / "target" / "upstream"
  val revision = Process(Seq("git", "rev-parse", "HEAD"), source).!!.trim
  require(revision == upstreamRevision, "Fetch exactly TACIT 0.2.3 at " + upstreamRevision)
  require(
    Process(Seq("git", "status", "--porcelain", "--untracked-files=all"), source).!!.trim.isEmpty,
    "Upstream must be unmodified with no additional sources"
  )
  source
}

lazy val common = Seq(
  scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked", "-Yexplicit-nulls", "-Wsafe-init", "-release:17"),
  assembly / assemblyMergeStrategy := {
    case PathList("META-INF", "services", _*) => MergeStrategy.concat
    case PathList("META-INF", _*)             => MergeStrategy.discard
    case "module-info.class"                  => MergeStrategy.discard
    case other                                => MergeStrategy.deduplicate
  }
)

lazy val library = project
  .in(file("library"))
  .settings(common)
  .settings(
    Compile / unmanagedSources ++= {
      val source = (LocalRootProject / prepare).value / "library"
      ((source * "*.scala").get().filterNot(_.getName == "project.scala") ++
        (source / "impl" * "*.scala").get())
    },
    Compile / sourceGenerators += Def.task {
      Def.uncached {
        val root = (LocalRootProject / baseDirectory).value
        val out = (Compile / sourceManaged).value / "GeneratedPolicy.scala"
        require(Process(Seq("python3", "policy.py", "--scala", out.getAbsolutePath), root).! == 0)
        Seq(out)
      }
    }.taskValue,
    Compile / resourceGenerators += Def.task {
      val out = (Compile / resourceManaged).value / "Interface.scala.txt"
      IO.copyFile(baseDirectory.value / "src/main/scala/ReadApi.scala", out)
      Seq(out)
    }.taskValue,
    scalacOptions ++= Seq("-language:experimental.captureChecking", "-language:experimental.modularity"),
    libraryDependencies ++= Seq(
      "com.openai" % "openai-java" % "4.81.0",
      "io.circe" %% "circe-core" % circePin,
      "io.circe" %% "circe-parser" % circePin
    ),
    assembly / assemblyJarName := "histmersion-reads.jar"
  )

lazy val sidecar = project
  .in(file("."))
  .settings(common)
  .settings(
    Compile / unmanagedSources ++= ((prepare.value / "src/main/scala") ** "*.scala").get(),
    scalacOptions ++= Seq("-Wunused:all", "-language:experimental.modularity"),
    libraryDependencies ++= Seq(
      "io.circe" %% "circe-core" % circePin,
      "io.circe" %% "circe-generic" % circePin,
      "io.circe" %% "circe-parser" % circePin,
      "com.github.scopt" %% "scopt" % "4.2.0",
      "org.scala-lang" %% "scala3-compiler" % scalaVersion.value,
      "org.scala-lang" %% "scala3-repl" % scalaVersion.value
    ),
    Compile / resourceGenerators += Def.task {
      val out = (Compile / resourceManaged).value / "version.properties"
      IO.write(out, "version=0.2.3-s14\nname=TACIT\n")
      Seq(out)
    }.taskValue,
    assembly / mainClass := Some("tacit.StartMCP"),
    assembly / assemblyJarName := "tacit-sidecar.jar",
    bundle := Def.uncached {
      val name = if scalaVersion.value == compilerPin then "bundle" else "bundle-" + scalaVersion.value
      val out = baseDirectory.value / "target" / name
      val converter = fileConverter.value
      IO.copyFile(converter.toPath((library / assembly).value).toFile, out / "histmersion-reads.jar")
      IO.copyFile(converter.toPath(assembly.value).toFile, out / "tacit-sidecar.jar")
    },
    policyTest := Def.uncached {
      require(Process(Seq("python3", "-m", "unittest", "-v", "test_policy.py"), baseDirectory.value).! == 0)
    },
    Test / test := {
      policyTest.value
      (Test / test).evaluated
    }
  )
