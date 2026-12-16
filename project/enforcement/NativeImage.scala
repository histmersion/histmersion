package histmersion.enforcement

import sbt.*
import sbt.Keys.*
import scala.sys.process.{Process, ProcessLogger}

object NativeImage {
  val nativeImage = taskKey[Unit]("M-NATIVE: builds the part's native image with the active GraalVM")
  val nativeHello =
    taskKey[Unit]("M-NATIVE: builds the native image, runs it once with --self-check and fails unless it says hello")

  private def binary(base: File, name: String): File = base / "target" / "native" / name

  def settings(name: String, mainClassName: String): Seq[Setting[?]] = Seq(
    nativeImage := Def.uncached {
      val log = streams.value.log
      val converter = fileConverter.value
      val classpath = (Runtime / fullClasspathAsJars).value
        .map(entry => converter.toPath(entry.data).toString)
        .mkString(java.io.File.pathSeparator)
      val home = file(System.getProperty("java.home"))
      val tool = home / "bin" / "native-image"
      if !tool.isFile then
        sys.error(s"[M-NATIVE] no native-image beside the active JDK ($home): activate the pinned GraalVM")
      val out = binary((ThisBuild / baseDirectory).value, name)
      IO.createDirectory(out.getParentFile)
      val command =
        Seq(
          tool.getAbsolutePath,
          "--no-fallback",
          "-J-Xmx10g",
          "-cp",
          classpath,
          "-o",
          out.getAbsolutePath,
          mainClassName
        )
      val exit = Process(command).!(ProcessLogger(line => log.info(line), line => log.warn(line)))
      if exit != 0 then sys.error(s"[M-NATIVE] native-image failed for $name (exit $exit)")
      log.info(s"[M-NATIVE] $name: ${out.length / 1024 / 1024} MiB")
    },
    nativeHello := Def.uncached {
      nativeImage.value
      val out = binary((ThisBuild / baseDirectory).value, name)
      val said = Process(Seq(out.getAbsolutePath, "--self-check")).!!
      if !said.contains("hello from the capture-checked native") then
        sys.error(s"[M-NATIVE] $name ran but did not say hello:\n$said")
      streams.value.log.info(s"[M-NATIVE] $name said: ${said.trim}")
    }
  )
}
