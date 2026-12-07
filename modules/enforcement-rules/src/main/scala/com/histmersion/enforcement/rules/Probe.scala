package com.histmersion.enforcement.rules

import dotty.tools.dotc.Driver
import dotty.tools.dotc.reporting.StoreReporter
import java.io.File
import java.nio.file.{Files, Path}

final case class Probe(options: List[String], classpath: String):
  def errors(sources: List[Path]): List[String] =
    errorsInto(Files.createTempDirectory("histmersion-probe"), sources)

  def errorsInto(output: Path, sources: List[Path]): List[String] =
    val arguments = options ++ List("-classpath", classpath, "-d", output.toString) ++ sources.map(_.toString)
    Driver().process(arguments.toArray, StoreReporter()).allErrors.map(_.message)

  def withClasspath(extra: Path): Probe = Probe(options, classpath + File.pathSeparator + extra.toString)

  def errors(placement: Placement, sources: Map[String, String]): List[String] =
    val root = Files.createTempDirectory("histmersion-probe-src")
    val paths = sources.toList.map { (relative, text) =>
      val path = root.resolve(relative)
      Files.createDirectories(path.getParent)
      Files.writeString(path, text)
    }
    Probe(options ++ Probe.pluginOptions(placement), classpath).errors(paths)

object Probe:
  def pluginOptions(placement: Placement): List[String] = List(
    s"-P:histmersion:area=${placement.area}",
    s"-P:histmersion:part=${placement.part}",
    s"-P:histmersion:configuration=${placement.configuration}",
    s"-P:histmersion:roots=${placement.roots.mkString(";")}"
  )

  def withPlugin(pluginJar: String, classpath: String, flags: List[String]): Probe =
    Probe(flags ++ List(s"-Xplugin:$pluginJar", "-Xplugin-require:histmersion"), classpath)
