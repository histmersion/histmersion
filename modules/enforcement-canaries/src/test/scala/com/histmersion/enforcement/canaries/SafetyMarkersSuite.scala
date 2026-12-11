package com.histmersion.enforcement.canaries

import com.histmersion.enforcement.rules.Probe
import java.io.File
import java.nio.file.Path
import munit.FunSuite
import scala.io.Source

final class SafetyMarkersSuite extends FunSuite:
  private def table(resource: String): Map[String, List[String]] =
    val source = Source.fromResource(resource)
    try
      source
        .getLines()
        .filter(_.nonEmpty)
        .map(_.split("\t").toList)
        .collect { case key :: values =>
          key -> values
        }
        .toMap
    finally source.close()

  private val inputs = table("histmersion/canary-inputs.tsv")
  private def input(key: String): String = inputs.get(key).flatMap(_.headOption).getOrElse(fail(s"no $key input"))
  private val flags = table("histmersion/parts.tsv")("plugins-fetchers")
  private val probe = Probe.withPlugin(
    pluginJar = input("plugin"),
    classpath = input("classpath") + File.pathSeparator + input("stainless"),
    flags = (flags ++ List("-language:experimental.captureChecking", "-language:experimental.safe")).distinct
  )
  private val root = Path.of(input("canaries")).resolve("safety-markers")

  test("safety-markers: safe compiler markers are admitted on an annotation-free class"):
    assertEquals(probe.errors(List(root.resolve("Generated.scala"))), Nil)

  test("safety-markers: a written assumption of safety is refused in a plugin"):
    val source = List(root.resolve("Written.scala"))
    val errors = Probe(probe.options.filterNot(_ == "-language:experimental.safe"), probe.classpath).errors(source)
    assert(errors.nonEmpty)
    assert(errors.forall(_.contains("[E-SUPPRESS]")), errors.mkString("\n"))
    assert(probe.errors(source).exists(_.contains("@assumeSafe cannot be used in safe mode")))
