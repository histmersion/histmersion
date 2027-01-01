package histmersion.enforcement

import com.github.sbt.git.SbtGit.git
import org.scalafmt.sbt.ScalafmtPlugin.autoImport.*
import org.scalajs.sbtplugin.ScalaJSPlugin
import sbt.*
import sbt.Keys.*

object HistmersionBuild extends AutoPlugin {
  override def trigger = allRequirements
  override def requires = plugins.JvmPlugin && plugins.RemoteCachePlugin

  val rulesProject: String = "enforcement-rules"
  val rootId: String = "histmersion"
  val untaggedVersion: String = "0.0.0-SNAPSHOT"

  val cacheStableVersion: Setting[?] =
    version := {
      val tagged = git.gitCurrentTags.value.nonEmpty
      val described = version.value
      if tagged then described else untaggedVersion
    }

  override def extraProjects: Seq[Project] = Architecture.parts.map(project)

  override def globalSettings: Seq[Setting[?]] = Seq(
    Global / onLoad := {
      val previous = (Global / onLoad).value
      (state: State) => LoadCheck.verified(previous(state))
    },
    Global / concurrentRestrictions ++= LocalLimits.restrictions(sys.env) :+ Tags.limit(serverCompile, 1),
    Global / localCacheDirectory := appConfiguration.value.baseDirectory.getCanonicalFile / "target" / "sbt-cache"
  ) ++ CiRemoteCache.settings(sys.env, sys.props.get("user.home")) ++ SuccessfulResultsCache.settings

  def root: Project =
    Project(rootId, file("."))
      .aggregate(Architecture.parts.map(p => LocalProject(p.id): ProjectReference)*)
      .settings(
        scalaVersion := Versions.scala,
        cacheStableVersion,
        Compile / unmanagedSourceDirectories := Nil,
        Test / unmanagedSourceDirectories := Nil,
        Compile / unmanagedResourceDirectories := Nil,
        Test / unmanagedResourceDirectories := Nil,
        scalafmtOnCompile := false
      )
      .settings(AssetComments.settings)
      .settings(LoadCheck.settings)
      .settings(SuiteGroups.settings)

  private def sourceRoots(part: Part, base: File, configuration: String): Seq[File] = {
    val shared = part.sharedSources.map(dir => file(dir).getAbsoluteFile)
    part.platform match {
      case Target.JS =>
        val origin = shared.getOrElse(base)
        Seq(origin / "src" / configuration / "scala", origin / "src" / configuration / "scalajs")
      case Target.JVM =>
        Seq(base / "src" / configuration / "scala", base / "src" / configuration / "scalajvm")
    }
  }

  private def resourceRoots(part: Part, base: File, configuration: String): Seq[File] = {
    val origin = part.sharedSources.map(dir => file(dir).getAbsoluteFile).getOrElse(base)
    Seq(origin / "src" / configuration / "resources")
  }

  private def rulesPluginOption: Def.Initialize[Task[Seq[String]]] = Def.task {
    val jar = fileConverter.value.toPath((LocalProject(rulesProject) / Compile / packageBin).value)
    Seq(s"-Xplugin:$jar", s"-P:histmersion:rules=${Hash.toHex(Hash(jar.toFile))}")
  }

  def expectedFlags(part: Part, configuration: Configuration): Seq[String] =
    if configuration == Test then Flags.test(part) else Flags.main(part)

  private def settings(part: Part): Seq[Setting[?]] = {
    val pluginOption: Def.Initialize[Task[Seq[String]]] =
      if part.rulesPlugin then rulesPluginOption else Def.task(Seq.empty[String])
    Seq(
      organization := "com.histmersion",
      cacheStableVersion,
      scalaVersion := Versions.scala,
      scalafmtOnCompile := false,
      libraryDependencies ++= part.libraries.flatMap(_.modules) ++ Libraries.tests.modules ++ Canary.extraLibraries(
        part
      ),
      Compile / unmanagedSourceDirectories := sourceRoots(part, baseDirectory.value, "main") ++
        Canary.extraSourceDirectories(part),
      Test / unmanagedSourceDirectories := sourceRoots(part, baseDirectory.value, "test"),
      Compile / unmanagedResourceDirectories := resourceRoots(part, baseDirectory.value, "main"),
      Test / unmanagedResourceDirectories := resourceRoots(part, baseDirectory.value, "test"),
      Compile / unmanagedSources / includeFilter := "*.scala",
      Test / unmanagedSources / includeFilter := "*.scala",
      Compile / scalacOptions := Flags.main(part) ++ pluginOption.value,
      Test / scalacOptions := Flags.test(part) ++ pluginOption.value,
      Compile / compile := (Compile / compile).dependsOn(Formatting.checked(Compile)).value,
      Test / compile := (Test / compile).dependsOn(Formatting.checked(Test)).value,
      update := Def.uncached(LibraryCheck.verified(part, update.value))
    ) ++ TimeoutThreadDump.settings ++ (part.platform match {
      case Target.JVM => Seq(Test / fork := true, Test / javaOptions += "-Xmx2g") ++ VolumeTests.settings
      case Target.JS  =>
        Seq(
          Compile / scalacOptions += "-scalajs",
          Test / scalacOptions += "-scalajs",
          ScalaJSPlugin.autoImport.scalaJSLinkerConfig ~= (_.withBatchMode(LocalLimits.linkerBatchMode(sys.env)))
        ) ++
          (if part.libraries.exists(library => library == Libraries.scalaJsDom || library == Libraries.laminar) then
             Seq(
               Test / ScalaJSPlugin.autoImport.jsEnv := Def.uncached(new org.scalajs.jsenv.jsdomnodejs.JSDOMNodeJSEnv())
             )
           else Seq.empty) ++ JsTestTimeLimit.settings
    }) ++ serverCompileLimit(part) ++ PartExtras.settings(part)
  }

  val serverCompile: Tags.Tag = Tags.Tag("server-compile")

  private def serverCompileLimit(part: Part): Seq[Setting[?]] =
    if part.area == Architecture.serverArea then
      Seq(Compile, Test).map(configuration =>
        configuration / compileIncremental := Def.uncached(
          (configuration / compileIncremental).tag(serverCompile).value
        )
      )
    else Seq.empty

  private def project(part: Part): Project = {
    val base = Project(part.id, file(part.directory))
      .settings(settings(part))
      .dependsOn((part.dependsOn ++ Canary.extraEdges(part)).map(id => ClasspathDependency(LocalProject(id), None))*)
      .dependsOn(Architecture.providedEdges(part).map(id => ClasspathDependency(LocalProject(id), Some("provided")))*)
      .dependsOn(
        Architecture.runtimeEdges(part).map(id => ClasspathDependency(LocalProject(id), Some("runtime->compile")))*
      )
      .dependsOn(Architecture.testEdges(part).map(id => ClasspathDependency(LocalProject(id), Some("test->compile")))*)
    part.platform match {
      case Target.JS  => base.enablePlugins(ScalaJSPlugin)
      case Target.JVM => base
    }
  }
}
