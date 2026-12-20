package histmersion.enforcement

import sbt.*
import sbt.Keys.*
import scala.sys.process.{Process, ProcessLogger}

object NativeImage {
  val nativeImage = taskKey[Unit]("M-NATIVE: builds the part's native image with the active GraalVM")
  val nativeHello =
    taskKey[Unit]("M-NATIVE: builds the native image, runs it once with --self-check and fails unless it says hello")
  val nativeImageCommand =
    taskKey[File](
      "M-NATIVE: writes the native-image command, one argument per line, so it can run after sbt exits"
    )
  private val nativeImageArguments =
    taskKey[Seq[String]]("M-NATIVE: the native-image command line for the part")
  val nativeImageOptions = settingKey[Seq[String]]("Shared native-image flags for images and the portable kit")

  val helloWord: String = "hello from the capture-checked native"

  private def binary(base: File, name: String): File = base / "target" / "native" / name

  def settings(name: String, mainClassName: String): Seq[Setting[?]] = Seq(
    nativeImageOptions := Seq(
      "--no-fallback",
      "-J-Xmx10g"
    ),
    nativeImageArguments := Def.uncached {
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
      Seq(tool.getAbsolutePath) ++ nativeImageOptions.value ++ Seq(
        "-cp",
        classpath,
        "-o",
        out.getAbsolutePath,
        mainClassName
      )
    },
    nativeImageCommand := Def.uncached {
      val written = binary((ThisBuild / baseDirectory).value, name + ".command")
      IO.writeLines(written, nativeImageArguments.value)
      streams.value.log.info(s"[M-NATIVE] $name: command written to $written")
      written
    },
    nativeImage := Def.uncached {
      val log = streams.value.log
      val command = nativeImageArguments.value
      val out = binary((ThisBuild / baseDirectory).value, name)
      val exit = Process(command).!(ProcessLogger(line => log.info(line), line => log.warn(line)))
      if exit != 0 then sys.error(s"[M-NATIVE] native-image failed for $name (exit $exit)")
      log.info(s"[M-NATIVE] $name: ${out.length / 1024 / 1024} MiB")
    },
    nativeHello := Def.uncached {
      nativeImage.value
      val out = binary((ThisBuild / baseDirectory).value, name)
      val said = Process(Seq(out.getAbsolutePath, "--self-check")).!!
      if !said.contains(helloWord) then sys.error(s"[M-NATIVE] $name ran but did not say hello:\n$said")
      streams.value.log.info(s"[M-NATIVE] $name said: ${said.trim}")
    }
  )
}
