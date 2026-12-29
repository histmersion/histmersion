package com.histmersion
package enforcement.canaries

import enforcement.rules.{Probe, Rule}

import munit.FunSuite

import java.io.File
import java.nio.file.{Files, Path}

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
  private val typeRoot = root.resolve("types")
  private val typeCanaries = Set(
    "NewtypeFromRuntimePure",
    "NewtypeFromRuntimeConstrained",
    "NewtypeOverNonLiteral",
    "LiftOutsideKernel",
    "SecretRevealedOutsideKernel",
    "GrantMintedOutsideOperations",
    "GrantMintedThroughInlineWrapper",
    "GrantConstructedOutsideKernel",
    "GrantFromProduct",
    "GrantSubclassed",
    "GrantEvidenceSupplied"
  )
  private val admittedRoot = root.resolve("admitted")
  private val admittedCases =
    Set(
      "CheckedPattern",
      "CastExpansion",
      "LibraryExpansion",
      "MacroExpansion",
      "FormatConstant",
      "NewtypeFromLiteral",
      "TransactionInUtilDatabase",
      "GrantMintedByOperations",
      "PluginCalledInsideGuard",
      "PluginApiTrust",
      "NullInMapFacade"
    )

  private val separationFlag = "-language:experimental.separationChecking"
  private val separationRoot = root.resolve("separation")
  private val separationCanaries = Map(
    "AliasedInputOutput" -> "Separation failure",
    "Unmarked" -> "does not extend `Stateful` or `Mutable`"
  )

  private val magnumRoot = root.resolve("compatibility").resolve("MagnumDbCodec")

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
      val on =
        Probe.withPlugin(pluginJar = plugin, classpath = classpath, flags).withClasspath(captureSupport).errors(sources)
      assert(on.nonEmpty, s"$canary compiled under capture checking: the escape is not caught")
      assertEquals(on.filter(ruleId.findFirstIn(_).isDefined), Nil, "a rule fired: the canary must fail in the checker")
      assert(on.exists(captureError.findFirstIn(_).isDefined), on.mkString("\n"))
      val off = Probe
        .withPlugin(
          pluginJar = plugin,
          classpath = classpath,
          flags.filterNot(flag => flag == captureFlag || flag == separationFlag)
        )
        .withClasspath(captureSupport)
      assertEquals(off.errors(sources), Nil, "without capture checking the canary must compile")

  private def compilerFlags(part: String): List[String] =
    flagsByPart
      .getOrElse(part, fail(s"$part is not a rules project"))
      .filterNot(flag => flag.startsWith("-P:histmersion:") || flag == "-Xplugin-require:histmersion")

  test("every adopted separation check has its compiler canary"):
    assertEquals(children(separationRoot).map(name).toSet, separationCanaries.keySet)

  for
    canaryDirectory <- children(separationRoot)
    partDirectory <- children(canaryDirectory)
  do
    test(s"${canaryPath(partDirectory)}: separation refuses it and capture checking alone admits it"):
      val flags = compilerFlags(name(partDirectory))
      assert(flags.contains(separationFlag), s"${name(partDirectory)} is not separation-checked")
      assert(flags.contains(captureFlag), "separation must retain capture checking")
      val sources = scalaFiles(partDirectory)
      val errors = Probe(flags, classpath).errors(sources)
      assert(errors.exists(_.contains(separationCanaries(name(canaryDirectory)))), errors.mkString("\n"))
      assertEquals(Probe(flags.filterNot(_ == separationFlag), classpath).errors(sources), Nil)

  test("every deferred library interaction has its compatibility canary"):
    assertEquals(
      children(root.resolve("compatibility")).map(name),
      List("ArrayBoundaries", "KindlingsDecoder", "MagnumDbCodec")
    )

  for partDirectory <- children(magnumRoot)
  do
    test(s"${canaryPath(partDirectory)}: Magnum DbCodec derivation still blocks separation checking"):
      val flags = compilerFlags(name(partDirectory))
      assert(!flags.contains(separationFlag), "remove the deferral when Magnum is compatible")
      val sources = scalaFiles(partDirectory)
      assertEquals(Probe(flags, classpath).errors(sources), Nil)
      val errors = Probe(flags :+ separationFlag, classpath).errors(sources).distinct
      assertEquals(errors.size, 2, errors.mkString("\n"))
      assert(errors.exists(_.contains("Seq[IArray[Int]]")), errors.mkString("\n"))
      assert(errors.exists(_.contains("IArray[Int]^{any}")), errors.mkString("\n"))

  for partDirectory <- children(root.resolve("compatibility").resolve("KindlingsDecoder"))
  do
    test(s"${canaryPath(partDirectory)}: Kindlings decoder output still blocks separation checking"):
      val flags = compilerFlags(name(partDirectory))
      assert(!flags.contains(separationFlag), "remove the deferral when Kindlings is compatible")
      val sources = scalaFiles(partDirectory)
      assertEquals(Probe(flags, classpath).errors(sources), Nil)
      val errors = Probe(flags :+ separationFlag, classpath).errors(sources)
      assert(errors.exists(_.contains("Cannot call update method update of _seen")), errors.mkString("\n"))
      assert(errors.exists(_.contains("capture set {_seen} is read-only")), errors.mkString("\n"))

  for partDirectory <- children(root.resolve("compatibility").resolve("ArrayBoundaries"))
  do
    test(s"${canaryPath(partDirectory)}: the byte-array boundary still blocks separation checking"):
      val flags = compilerFlags(name(partDirectory))
      assert(!flags.contains(separationFlag), "remove the deferral when the array boundary is compatible")
      val sources = scalaFiles(partDirectory)
      assertEquals(Probe(flags, classpath).errors(sources), Nil)
      val errors = Probe(flags :+ separationFlag, classpath).errors(sources)
      assert(errors.nonEmpty, "the array boundary now passes separation checking")
      val expected =
        if name(partDirectory) == "util-process-infra" then "outlives its scope"
        else "cannot flow into capture set {}"
      assert(errors.exists(_.contains(expected)), errors.mkString("\n"))

  private def withSupport(flags: List[String], partDirectory: Path): Probe =
    val support = scalaFiles(partDirectory.resolve("support"))
    val probe = Probe.withPlugin(pluginJar = plugin, classpath = classpath, flags = flags)
    if support.isEmpty then probe
    else
      val output = Files.createTempDirectory("canary-support")
      assertEquals(Probe(List("-source:future", captureFlag), classpath).errorsInto(output, support), Nil)
      probe.withClasspath(output)

  test("every type-level refusal of rewrite/design/kernel.md has its canary, and every admitted case is listed"):
    assertEquals(children(typeRoot).map(name).toSet, typeCanaries)
    assertEquals(children(admittedRoot).map(name).toSet, admittedCases)

  for
    canaryDirectory <- children(typeRoot)
    partDirectory <- children(canaryDirectory).filter(Files.isDirectory(_))
  do
    test(s"${canaryPath(partDirectory)}: the kernel's types refuse it with their own error, no rule firing"):
      val flags = flagsByPart.getOrElse(name(partDirectory), fail(s"${name(partDirectory)} is not a rules project"))
      val expected = expectedErrors(canaryDirectory.resolve("expected"))
      val errors = withSupport(flags, partDirectory).errors(scalaFiles(partDirectory))
      assert(errors.nonEmpty, s"${name(canaryDirectory)} compiled: the kernel admits it")
      assertEquals(errors.filter(ruleId.findFirstIn(_).isDefined), Nil, "a rule fired: the type must refuse it")
      assert(expected.forall(line => errors.exists(_.contains(line))), errors.mkString("\n"))

  for
    caseDirectory <- children(admittedRoot)
    partDirectory <- children(caseDirectory)
  do
    test(s"${canaryPath(partDirectory)}: the kernel's types admit it under every rule of the part"):
      val flags = flagsByPart.getOrElse(name(partDirectory), fail(s"${name(partDirectory)} is not a rules project"))
      assertEquals(withSupport(flags, partDirectory).errors(scalaFiles(partDirectory)), Nil)

  private def expectedErrors(path: Path): List[String] =
    Files.readAllLines(path).asScala.toList.filter(_.nonEmpty)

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
        if support.isEmpty then Probe.withPlugin(pluginJar = plugin, classpath = classpath, flags)
        else
          val output = Files.createTempDirectory("canary-support")
          assertEquals(Probe(List("-source:future", captureFlag), classpath).errorsInto(output, support), Nil)
          Probe.withPlugin(pluginJar = plugin, classpath = classpath, flags).withClasspath(output)
      val canary = scalaFiles(caseDirectory)
      assert(canary.nonEmpty, s"${caseDirectory.toString} holds no canary")
      val refused = probe.errors(canary)
      val safe = "-language:experimental.safe"
      val early = "@assumeSafe cannot be used in safe mode"
      val errors =
        if id == "E-SUPPRESS" && flags.contains(safe) && refused.exists(_.contains(early)) then
          assert(refused.forall(_.contains(early)), refused.mkString("\n"))
          Probe.withPlugin(pluginJar = plugin, classpath = classpath, flags = flags.filterNot(_ == safe)).errors(canary)
        else refused
      assert(errors.nonEmpty, s"the $id canary in $part compiled: the rule is off")
      val found = errors.flatMap(ruleId.findAllMatchIn(_).flatMap(_.subgroups)).collect { case id: String => id }.toSet
      assertEquals(found, Set(id), errors.mkString("\n"))
      assertEquals(errors.filter(ruleId.findFirstIn(_).isEmpty), Nil, "the canary fails for another reason as well")
