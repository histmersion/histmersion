import sbt.*
import sbt.given
import sbt.Keys.*
import sbt.librarymanagement.LibraryManagementCodec.given
import sbt.util.CacheImplicits.given

object NativeImage extends AutoPlugin {
  override def requires = plugins.JvmPlugin

  object autoImport {
    val nativeImage = taskKey[Unit]("Build a GraalVM native image for this module")
    val nativeImageName = settingKey[String]("The native binary's file name, in the module's target/")
    val nativeImageOptions = settingKey[Seq[String]]("This module's own native-image flags")
    val writeClasspath = taskKey[Unit]("Write the module classpath to target/classpath.txt")
  }
  import autoImport.*

  override def projectSettings: Seq[Setting[?]] = Seq(
    nativeImageOptions := Nil,
    nativeImage := Def.uncached {
      val log = streams.value.log
      val conv = fileConverter.value
      val entries = (Runtime / fullClasspath).value.map(a => conv.toPath(a.data).toFile)
      val cp = Sloth
        .patch(
          log,
          (ThisBuild / Sloth.autoImport.slothJar).value,
          entries,
          target.value / "sloth",
          (ThisBuild / baseDirectory).value / "target" / "sloth-store"
        )
        .mkString(java.io.File.pathSeparator)
      val mainCls = (Compile / mainClass).value.getOrElse(sys.error("nativeImage: no Compile / mainClass"))
      val out = target.value / nativeImageName.value
      IO.delete(((Compile / resourceDirectory).value / "META-INF" / "native-image" * "agent-pid*").get())
      checkNoLegacyConfigs((Compile / resourceDirectory).value / "META-INF" / "native-image")
      val ni = (pinnedGraalVmHome() / "bin" / "native-image").getAbsolutePath
      log.info(s"native-image → $out")
      val xmx = sys.env.get("HISTMERSION_NATIVE_XMX").map(_.trim).filter(_.nonEmpty).map(x => s"-J-Xmx$x")
      val par =
        sys.env.get("HISTMERSION_NATIVE_PARALLELISM").map(_.trim).filter(_.nonEmpty).map(p => s"--parallelism=$p")
      val cmd = Seq(ni) ++ xmx ++ par ++ nativeImageOptions.value ++ Seq("-cp", cp, mainCls, out.getAbsolutePath)
      val rc = scala.sys.process.Process(cmd).!
      if rc != 0 then sys.error(s"native-image failed (exit $rc)")
      log.info(s"native image built → $out")
    },
    writeClasspath := Def.uncached {
      val conv = fileConverter.value
      val cp = (Runtime / fullClasspath).value
        .map(a => conv.toPath(a.data).toFile)
        .mkString(java.io.File.pathSeparator)
      val f = target.value / "classpath.txt"
      IO.write(f, cp)
      streams.value.log.info(s"classpath → $f")
    },
    Compile / run / fork := true,
    Compile / runMain / fork := true,
    Compile / run / javaOptions += agentOption((Compile / resourceDirectory).value),
    Compile / runMain / javaOptions += agentOption((Compile / resourceDirectory).value)
  )

  private def agentOption(resourceDir: File): String =
    pinnedGraalVmHome()
    val dir = resourceDir / "META-INF" / "native-image"
    IO.createDirectory(dir)
    s"-agentlib:native-image-agent=config-merge-dir=${dir.getAbsolutePath}"

  lazy val pinnedGraalVm: String =
    IO.readLines(file("scripts") / "bundle" / "graalvm-pins.txt")
      .map(_.trim)
      .find(line => line.nonEmpty && !line.startsWith("#"))
      .map(_.split("\\s+").head)
      .getOrElse(sys.error("scripts/bundle/graalvm-pins.txt pins no GraalVM version"))

  def pinnedGraalVmHome(): File = {
    val home = file(sys.props("java.home"))
    val release = home / "release"
    val version =
      if release.exists then
        IO.readLines(release).collectFirst { case s"""JAVA_VERSION="$v"""" => v }.getOrElse("unknown")
      else "unknown"
    if version != pinnedGraalVm || !(home / "bin" / "native-image").exists then
      sys.error(
        s"sbt runs on JDK $version ($home), not GraalVM CE $pinnedGraalVm with native-image (scripts/bundle/graalvm-pins.txt).\n" +
          "  In the checkout run `sdk env install && sdk env`, then start sbt again."
      )
    home
  }

  val legacyConfigs = Seq(
    "jni-config.json",
    "predefined-classes-config.json",
    "proxy-config.json",
    "reflect-config.json",
    "resource-config.json",
    "serialization-config.json"
  )

  def checkNoLegacyConfigs(dir: File): Unit = {
    val found = legacyConfigs.map(dir / _).filter(_.exists)
    if found.nonEmpty then
      sys.error(
        s"legacy native-image metadata beside reachability-metadata.json: ${found.map(_.getName).mkString(", ")} in $dir\n" +
          "  these come from a tracing-agent run under a JDK other than the one pinned in scripts/bundle/graalvm-pins.txt.\n" +
          "  Delete them, then regenerate with the pinned JDK (CLAUDE.md, 'The tracing-agent rule')."
      )
  }
}
