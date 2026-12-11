package com.histmersion.enforcement.canaries

import com.histmersion.enforcement.rules.Probe
import java.io.File
import java.nio.file.Path
import munit.FunSuite
import scala.io.Source

final class PluginSafetySuite extends FunSuite:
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
  private val classpath = input("classpath") + File.pathSeparator + input("stainless")
  private val flags = table("histmersion/parts.tsv")
  private val root = Path.of(input("canaries")).resolve("plugin-safety")
  private val safe = "-language:experimental.safe"
  private val separation = "-language:experimental.separationChecking"

  private val refusals = Map(
    "UnsafeGlobal" -> "from safe code",
    "ImportedFeature" -> "from safe code",
    "Cast" -> "asInstanceOf",
    "Reflection" -> "from safe code",
    "Suppression" -> "E-SUPPRESS",
    "GrantEscape" -> "outlives its scope",
    "Null" -> "Null"
  )

  test("the generated policy separates main and test for plugins and used upstreams"):
    for (part, options) <- flags if part.startsWith("plugins-") || part.startsWith("upstreams-") do
      assert(options.contains("-language:experimental.captureChecking"), part)
      assert(options.contains(separation), part)
      assert(options.contains("-Yexplicit-nulls"), part)
      assertEquals(options.contains(safe), !part.endsWith("-test"), part)

  for (name, expected) <- refusals do
    test(s"plugin-safety/$name: the generated plugin policy refuses $name"):
      val source = root.resolve(name).resolve(s"$name.scala")
      val errors = Probe
        .withPlugin(pluginJar = input("plugin"), classpath = classpath, flags = flags("plugins-fetchers"))
        .errors(List(source))
      assert(errors.nonEmpty, s"$name compiled")
      assert(errors.exists(_.contains(expected)), errors.mkString("\n"))

  test("plugin-safety/ScopedCall: the generated plugin policy permits an ordinary pure class"):
    val source = root.resolve("ScopedCall").resolve("ScopedCall.scala")
    assertEquals(
      Probe
        .withPlugin(
          pluginJar = input("plugin"),
          classpath = classpath,
          flags = flags("plugins-fetchers").filterNot(_ == safe)
        )
        .errors(List(source)),
      Nil
    )
    assertEquals(
      Probe
        .withPlugin(pluginJar = input("plugin"), classpath = classpath, flags = flags("plugins-fetchers"))
        .errors(List(source)),
      Nil
    )
