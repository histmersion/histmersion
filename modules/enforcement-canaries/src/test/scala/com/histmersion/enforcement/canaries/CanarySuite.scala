package com.histmersion.enforcement.canaries

import com.histmersion.enforcement.rules.{Probe, Rule}
import java.io.File
import java.nio.file.{Files, Path}
import munit.FunSuite
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class CanarySuite extends FunSuite:
  private val ruleId = """\[(E-[A-Z]+(?:-[A-Z]+)*)\]""".r

  private def lines(resource: String): List[String] =
    val source = Source.fromResource(resource)
    try source.getLines().filter(_.nonEmpty).toList
    finally source.close()

  private def table(resource: String): Map[String, List[String]] =
    lines(resource).map(_.split("\t").toList).collect { case key :: values => key -> values }.toMap

  private val inputs = table("histmersion/canary-inputs.tsv")
  private def input(key: String): String = inputs.get(key).flatMap(_.headOption).getOrElse(fail(s"no $key input"))

  private val root = Path.of(input("canaries"))
  private val classpath = input("classpath") + File.pathSeparator + input("stainless")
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

  private val captureFlag = "-language:experimental.captureChecking"
  private val captureError = """(?i)captur|outlives its scope|cannot flow into""".r
  private val captureRoot = root.resolve("capture")
  private val captureCanaries = Set(
    "ForkEscapes",
    "TxReturned",
    "TxClosureEscapes",
    "CursorEscapes",
    "SessionEscapes",
    "GrantEscapes",
    "SecretLeaks"
  )

  private lazy val captureSupport: Path =
    val output = Files.createTempDirectory("canary-capture-support")
    val errors =
      Probe(List("-source:future", captureFlag), classpath)
        .errorsInto(output, scalaFiles(captureRoot.resolve("support")))
    assertEquals(errors, Nil)
    output

  test("every capability escape of rewrite/enforcement.md §5.8 has its capture canary"):
    assertEquals(children(captureRoot).map(name).filterNot(_ == "support").toSet, captureCanaries)

  for
    canaryDirectory <- children(captureRoot).filterNot(directory => name(directory) == "support")
    partDirectory <- children(canaryDirectory)
  do
    val canary = name(canaryDirectory)
    val part = name(partDirectory)
    test(s"${canaryPath(partDirectory)}: the capture checker refuses it, and it compiles without the flag"):
      val flags = flagsByPart.getOrElse(part, fail(s"$part is not a project the rules plugin runs in"))
      assert(flags.contains(captureFlag), s"$part is not capture-checked")
      val sources = scalaFiles(partDirectory)
      val on = Probe.withPlugin(plugin, classpath, flags).withClasspath(captureSupport).errors(sources)
      assert(on.nonEmpty, s"$canary compiled under capture checking: the escape is not caught")
      assertEquals(on.filter(ruleId.findFirstIn(_).isDefined), Nil, "a rule fired: the canary must fail in the checker")
      assert(on.exists(captureError.findFirstIn(_).isDefined), on.mkString("\n"))
      val off = Probe.withPlugin(plugin, classpath, flags.filterNot(_ == captureFlag)).withClasspath(captureSupport)
      assertEquals(off.errors(sources), Nil, "without capture checking the canary must compile")

  private def name(path: Path): String = path.getFileName.toString

  private def canaryPath(directory: Path): String =
    root.relativize(directory).iterator.asScala.map(_.toString).mkString("/")

  test("every rule has a canary and every canary names a rule"):
    assertEquals(children(root.resolve("compile")).map(name).toSet, compileRules)
    assertEquals(children(root.resolve("builds")).map(name).toSet, buildRules)

  test("every build canary says what to run"):
    children(root.resolve("builds")).foreach { canary =>
      assert(Files.isRegularFile(canary.resolve("command")), s"${canary.toString} has no command file")
    }

  private def cases(partDirectory: Path): List[Path] =
    val own = if scalaFiles(partDirectory).nonEmpty then List(partDirectory) else Nil
    own ++ children(partDirectory).filter(child => Files.isDirectory(child) && name(child) != "support")

  test("every part directory of a compile canary holds a canary or cases of one"):
    for
      ruleDirectory <- children(root.resolve("compile"))
      partDirectory <- children(ruleDirectory)
    do assert(cases(partDirectory).nonEmpty, s"${partDirectory.toString} holds no canary")

  for
    ruleDirectory <- children(root.resolve("compile"))
    partDirectory <- children(ruleDirectory)
    caseDirectory <- cases(partDirectory)
  do
    val id = name(ruleDirectory)
    val part = name(partDirectory)
    test(s"${canaryPath(caseDirectory)}: the canary in $part does not compile, and fails with $id only"):
      val flags = flagsByPart.getOrElse(part, fail(s"$part is not a project the rules plugin runs in"))
      val support =
        (scalaFiles(partDirectory.resolve("support")) ++ scalaFiles(caseDirectory.resolve("support"))).distinct
      val probe =
        if support.isEmpty then Probe.withPlugin(plugin, classpath, flags)
        else
          val output = Files.createTempDirectory("canary-support")
          assertEquals(Probe(List("-source:future", captureFlag), classpath).errorsInto(output, support), Nil)
          Probe.withPlugin(plugin, classpath, flags).withClasspath(output)
      val canary = scalaFiles(caseDirectory)
      assert(canary.nonEmpty, s"${caseDirectory.toString} holds no canary")
      val errors = probe.errors(canary)
      assert(errors.nonEmpty, s"the $id canary in $part compiled: the rule is off")
      val found = errors.flatMap(ruleId.findAllMatchIn(_).flatMap(_.subgroups)).collect { case id: String => id }.toSet
      assertEquals(found, Set(id), errors.mkString("\n"))
      assertEquals(errors.filter(ruleId.findFirstIn(_).isEmpty), Nil, "the canary fails for another reason as well")
