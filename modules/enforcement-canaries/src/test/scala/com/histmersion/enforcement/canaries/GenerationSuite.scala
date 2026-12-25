package com.histmersion.enforcement.canaries

import com.histmersion.enforcement.rules.Probe
import java.io.File
import java.nio.file.{Files, Path}
import munit.FunSuite
import scala.concurrent.duration.Duration
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class GenerationSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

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

  private lazy val spi: Probe =
    val sourceRoot = root.getParent.getParent.getParent.getParent
      .resolve("modules/plugin-api/src/main/scala/com/histmersion/plugin/api")
    val stream = Files.list(sourceRoot)
    val sources = try
      stream.iterator.asScala
        .filter(path => path.toString.endsWith(".scala") && path.getFileName.toString != "Json.scala")
        .toList
    finally stream.close()
    val output = Files.createTempDirectory("canary-plugin-spi")
    val errors = Probe
      .withPlugin(pluginJar = input("plugin"), classpath = classpath, flags = flags("plugin-api"))
      .errorsInto(output, sources)
    assertEquals(errors, Nil)
    Probe
      .withPlugin(pluginJar = input("plugin"), classpath = classpath, flags = flags("plugins-fetchers"))
      .withClasspath(output)

  private lazy val generation: Probe =
    val repository = root.getParent.getParent.getParent.getParent
    val output = Files.createTempDirectory("canary-plugin-generation")
    val stages = List(
      "util-http-model" -> List(
        "modules/util/http/model/src/main/scala/com/histmersion/util/http/Url.scala",
        "modules/util/http/model/src/main/scala/com/histmersion/util/http/Header.scala"
      ),
      "util-plugins-model" -> List(
        "modules/util/plugins/model/src/main/scala/com/histmersion/util/plugins/Grants.scala",
        "modules/util/plugins/model/src/main/scala/com/histmersion/util/plugins/KnownContributions.scala",
        "modules/util/plugins/model/src/main/scala/com/histmersion/util/plugins/Staged.scala"
      ),
      "util-plugins-infra" -> List(
        "modules/util/plugins/infra/src/main/scala/com/histmersion/util/plugins/PluginGeneration.scala"
      )
    )
    for (part, paths) <- stages do
      val errors = Probe
        .withPlugin(pluginJar = input("plugin"), classpath = spi.classpath, flags = flags(part))
        .withClasspath(output)
        .errorsInto(output, paths.map(repository.resolve))
      assertEquals(errors, Nil)
    Probe
      .withPlugin(pluginJar = input("plugin"), classpath = spi.classpath, flags = flags("util-plugins-infra"))
      .withClasspath(output)

  for name <- List("GrantReturn", "UnrelatedGrant", "FallbackEscape") do
    test(s"plugin-safety/$name: the checked SPI refuses $name"):
      val errors = spi.errors(List(root.resolve(name).resolve(s"$name.scala")))
      assert(errors.nonEmpty, s"$name compiled")
      assert(errors.forall(error => !error.contains("[E-")), errors.mkString("\n"))
      assert(errors.exists(_.contains("capture set")), errors.mkString("\n"))

  test("plugin-safety/RetainedGrant: the checked SPI permits retention of the registering generation's grant"):
    assertEquals(spi.errors(List(root.resolve("RetainedGrant/RetainedGrant.scala"))), Nil)

  test("plugin-safety/PlainConsumer: an ordinary external consumer needs no experimental compiler flag"):
    val ordinary = spi.options.filterNot(option =>
      option == safe || option == separation || option == "-language:experimental.captureChecking"
    )
    assert(!ordinary.contains("-experimental"))
    assertEquals(Probe(ordinary, spi.classpath).errors(List(root.resolve("PlainConsumer/PlainConsumer.scala"))), Nil)

  test("plugin-safety/GenerationCall: the real generation bracket lends a retained contribution for a data result"):
    assertEquals(generation.errors(List(root.resolve("GenerationCall/GenerationCall.scala"))), Nil)

  for name <- List("GenerationReturn", "GenerationClosure", "ValueEscape") do
    test(s"plugin-safety/$name: the real generation bracket refuses $name"):
      val errors = generation.errors(List(root.resolve(name).resolve(s"$name.scala")))
      assert(errors.nonEmpty, s"$name compiled")
      assert(errors.forall(error => !error.contains("[E-")), errors.mkString("\n"))
      assert(errors.exists(_.contains("capture set")), errors.mkString("\n"))
