package com.histmersion.enforcement.canaries

import com.histmersion.enforcement.rules.{Probe, Rule}
import java.nio.file.{Files, Path}
import munit.FunSuite
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class CanarySuite extends FunSuite:
  private val ruleId = """\[(E-[A-Z]+)\]""".r

  private def lines(resource: String): List[String] =
    val source = Source.fromResource(resource)
    try source.getLines().filter(_.nonEmpty).toList
    finally source.close()

  private def table(resource: String): Map[String, List[String]] =
    lines(resource).map(_.split("\t").toList).collect { case key :: values => key -> values }.toMap

  private val inputs = table("histmersion/canary-inputs.tsv")
  private def input(key: String): String = inputs.get(key).flatMap(_.headOption).getOrElse(fail(s"no $key input"))

  private val root = Path.of(input("canaries"))
  private val classpath = input("classpath")
  private val plugin = input("plugin")
  private val flagsByPart = table("histmersion/parts.tsv")
  private val buildRules: Set[String] = lines("histmersion/build-rules.txt").toSet
  private val compileRules: Set[String] = Rule.values.map(_.id).toSet

  private def children(directory: Path): List[Path] =
    if !Files.isDirectory(directory) then Nil
    else
      val stream = Files.list(directory)
      try stream.iterator.asScala.toList.sortBy(_.toString)
      finally stream.close()

  private def scalaFiles(directory: Path): List[Path] = children(directory).filter(_.toString.endsWith(".scala"))

  private def name(path: Path): String = path.getFileName.toString

  test("every rule has a canary and every canary names a rule"):
    assertEquals(children(root.resolve("compile")).map(name).toSet, compileRules)
    assertEquals(children(root.resolve("builds")).map(name).toSet, buildRules)

  test("every build canary says what to run"):
    children(root.resolve("builds")).foreach { canary =>
      assert(Files.isRegularFile(canary.resolve("command")), s"${canary.toString} has no command file")
    }

  for
    ruleDirectory <- children(root.resolve("compile"))
    partDirectory <- children(ruleDirectory)
  do
    val id = name(ruleDirectory)
    val part = name(partDirectory)
    test(s"$id: the canary in $part does not compile, and fails with $id only"):
      val flags = flagsByPart.getOrElse(part, fail(s"$part is not a project the rules plugin runs in"))
      val support = scalaFiles(partDirectory.resolve("support"))
      val probe =
        if support.isEmpty then Probe.withPlugin(plugin, classpath, flags)
        else
          val output = Files.createTempDirectory("canary-support")
          assertEquals(Probe(List("-source:future"), classpath).errorsInto(output, support), Nil)
          Probe.withPlugin(plugin, classpath, flags).withClasspath(output)
      val canary = scalaFiles(partDirectory)
      assert(canary.nonEmpty, s"${partDirectory.toString} holds no canary")
      val errors = probe.errors(canary)
      assert(errors.nonEmpty, s"the $id canary in $part compiled: the rule is off")
      val found = errors.flatMap(ruleId.findAllMatchIn(_).flatMap(_.subgroups)).collect { case id: String => id }.toSet
      assertEquals(found, Set(id), errors.mkString("\n"))
      assertEquals(errors.filter(ruleId.findFirstIn(_).isEmpty), Nil, "the canary fails for another reason as well")
