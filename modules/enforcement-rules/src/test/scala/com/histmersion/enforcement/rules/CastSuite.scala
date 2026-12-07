package com.histmersion.enforcement.rules

import dotty.tools.dotc.{Compiler, Driver}
import dotty.tools.dotc.ast.tpd.Tree
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Phases.Phase
import dotty.tools.dotc.plugins.PluginPhase
import dotty.tools.dotc.reporting.StoreReporter
import dotty.tools.dotc.transform.Staging
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.language.adhocExtensions

final class CastSuite extends munit.FunSuite:
  private val classpath = sys.props("histmersion.classpath")
  private val flags = List("-source:future", "-unchecked", "-Werror")
  private val probe = Probe.withPlugin(sys.props("histmersion.rules.plugin"), classpath, flags)
  private val placement = Placement("library", "infra", List("com.histmersion.domain.library"))
  private val header = "package com.histmersion.domain.library.sources\n\n"

  private def check(body: String, refused: Boolean)(using munit.Location): Unit =
    val source = header + "final class A:\n  " + body + "\n"
    val errors = probe.errors(placement, Map("src/main/scala/A.scala" -> source))
    if refused then
      assert(errors.nonEmpty)
      assert(errors.forall(_.contains(Rule.Cast.id)), errors.mkString("\n"))
    else assertEquals(errors, Nil)

  for
    part <- List("infra", "plugin", "compiler-plugin")
    configuration <- List("main", "test")
    method <- List("asInstanceOf", "isInstanceOf")
  do
    test(s"E-CAST: $method is refused in $part $configuration sources"):
      val source = header + s"final class A:\n  def value(raw: Any): Any = raw.$method[String]\n"
      val errors = probe.errors(placement.copy(part = part), Map(s"src/$configuration/scala/A.scala" -> source))
      assertEquals(errors.size, 1, errors.mkString("\n"))
      assert(errors.forall(_.contains(Rule.Cast.id)), errors.mkString("\n"))

  for (name, selector, pattern) <- List(
      ("erased argument", "Matchable", "values: List[String]"),
      ("nested extractor", "Option[Matchable]", "Some(values: List[String])"),
      ("deep extractor", "Option[Option[Matchable]]", "Some(Some(values: List[String]))")
    )
  do
    test(s"E-CAST: an unchecked $name is refused"):
      check(s"def value(raw: $selector): Int = raw match { case $pattern => values.size; case _ => 0 }", refused = true)

  test("E-CAST: a generic catch pattern is refused"):
    check(
      "final class Failure[A] extends Exception\n  def value(raw: => Int): Int = try raw catch { case _: Failure[String] => 0 }",
      refused = true
    )

  test("E-CAST: checked patterns, wildcard type arguments and generated case methods are admitted"):
    check(
      "final case class Cell[A](value: A)\n  def value(raw: Matchable): Int = raw match { case text: String => text.length; case values: List[?] => values.size; case _ => 0 }",
      refused = false
    )

  test("E-CAST: an inferred type argument checked by the scrutinee is admitted"):
    check(
      "def value[A](raw: List[A]): Int = raw match { case values: List[A] => values.size }",
      refused = false
    )

  test("E-CAST: a TypeTest-supported pattern is admitted"):
    check(
      "import scala.reflect.TypeTest\n  def value[A](raw: Any)(using TypeTest[Any, A]): Int = raw match { case _: A => 1; case _ => 0 }",
      refused = false
    )

  test("E-CAST: a GADT pattern is admitted"):
    check(
      "enum Shape[A] { case Text(value: String) extends Shape[String] }\n  def value[A](raw: Shape[A]): String = raw match { case Shape.Text(text) => text }",
      refused = false
    )

  test("E-CAST: an opaque checked pattern is admitted in its defining scope"):
    check(
      "opaque type Word = String\n  def value(raw: Matchable): Int = raw match { case text: Word => text.length; case _ => 0 }",
      refused = false
    )

  test("E-CAST: an unchecked alternative is refused"):
    check(
      "def value(raw: Matchable): Int = raw match { case _: List[String] | _: Vector[String] => 1; case _ => 0 }",
      refused = true
    )

  test("E-CAST: same-file inline definitions are checked"):
    check("inline def value(raw: Any): String = raw.asInstanceOf[String]", refused = true)

  test("E-CAST: overloads with cast-like names are ordinary methods"):
    check(
      "def asInstanceOf(raw: Int): Int = raw\n  def isInstanceOf(raw: Int): Int = raw\n  def value: Int = asInstanceOf(1) + isInstanceOf(2)",
      refused = false
    )

  final private class BootstrapDriver extends Driver:
    override protected def newCompiler(using Context): Compiler = new Compiler:
      override def phases: List[List[Phase]] = super.phases.flatMap { group =>
        if group.exists(_.phaseName == Staging.name) then
          List(
            List(new PluginPhase:
              val phaseName: String = "histmersion-bootstrap-casts"
              override def transformUnit(tree: Tree)(using Context): Tree =
                CastRules.calls(tree)
                tree),
            group
          )
        else if group.exists(_.phaseName == "erasure") then List(List(CastPatternPhase()), group)
        else List(group)
      }

  private def bootstrapErrors(sources: List[Path]): List[String] =
    val output = Files.createTempDirectory("histmersion-bootstrap-casts")
    val arguments = flags ++ List("-classpath", classpath, "-d", output.toString) ++ sources.map(_.toString)
    BootstrapDriver().process(arguments.toArray, StoreReporter()).allErrors.map(_.message)

  test("E-CAST: the bootstrap checker refuses calls and nested unchecked patterns"):
    for body <- List(
        "def value(raw: Any): String = raw.asInstanceOf[String]",
        "def value(raw: Any): Boolean = raw.isInstanceOf[String]",
        "def value(raw: Option[Matchable]): Int = raw match { case Some(values: List[String]) => values.size; case _ => 0 }"
      )
    do
      val source = Files.createTempDirectory("histmersion-bootstrap-canary").resolve("A.scala")
      val _ = Files.writeString(source, header + "final class A:\n  " + body + "\n")
      val errors = bootstrapErrors(List(source))
      assertEquals(errors.size, 1, errors.mkString("\n"))
      assert(errors.forall(_.contains(Rule.Cast.id)), errors.mkString("\n"))

  test("E-CAST: the compiler plugin's own main and test sources obey the rule"):
    val root = Iterator
      .iterate(Path.of("").toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(path => Files.isDirectory(path.resolve("modules/enforcement-rules/src")))
      .getOrElse(fail("cannot locate enforcement-rules sources"))
      .resolve("modules/enforcement-rules/src")
    val stream = Files.walk(root)
    val sources = try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toList
    finally stream.close()
    assert(sources.nonEmpty)
    assertEquals(bootstrapErrors(sources), Nil)
