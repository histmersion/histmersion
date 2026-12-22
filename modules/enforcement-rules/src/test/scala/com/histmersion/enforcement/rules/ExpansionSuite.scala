package com.histmersion.enforcement.rules

import java.io.File
import java.nio.file.{Files, Path}

final class ExpansionSuite extends munit.FunSuite:
  private val classpath = sys.props("histmersion.classpath") + File.pathSeparator + sys.props("histmersion.stainless")
  private val flags = List("-source:future", "-language:experimental.captureChecking")
  private val probe = Probe.withPlugin(sys.props("histmersion.rules.plugin"), classpath, flags)
  private val placement = Placement("library", "infra", List("com.histmersion.domain.library"))
  private val header = "package com.histmersion.domain.library.sources\n\n"
  private val ruleId = """\[(E-[A-Z]+(?:-[A-Z]+)*)\]""".r

  final private case class Example(name: String, body: String, rules: Set[Rule])

  private val examples = List(
    Example("nowarn", "{ import scala.annotation.nowarn; @nowarn val n = 1; n }", Set(Rule.Suppress)),
    Example("suppressWarnings", "{ @SuppressWarnings(Array(\"unchecked\")) val n = 1; n }", Set(Rule.Suppress)),
    Example("unchecked", "{ val n: Any = 1; (n: @unchecked) match { case _: Int => 1 } }", Set(Rule.Suppress)),
    Example(
      "uncheckedVariance",
      "{ import scala.annotation.unchecked.uncheckedVariance; class Cell[+A] { def value(a: A @uncheckedVariance): A = a }; new Cell[Int].value(1) }",
      Set(Rule.Suppress)
    ),
    Example("unsafeNulls", "{ import scala.language.unsafeNulls; 1 }", Set(Rule.Suppress)),
    Example(
      "uncheckedStable",
      "{ import scala.annotation.unchecked.uncheckedStable; class Cell { @uncheckedStable val n = 1 }; new Cell().n }",
      Set(Rule.Suppress)
    ),
    Example(
      "uncheckedCaptures",
      "{ import scala.annotation.unchecked.uncheckedCaptures; @uncheckedCaptures var n = 1; n += 1; n }",
      Set(Rule.Suppress)
    ),
    Example(
      "unsafeCaptures",
      "{ import scala.caps.unsafe.unsafeAssumePure; 1.unsafeAssumePure }",
      Set(Rule.Suppress)
    ),
    Example(
      "refine",
      "{ import io.github.iltotore.iron.assume; assume(1) }",
      Set(Rule.Assume)
    ),
    Example("nullLiteral", "null", Set(Rule.Null)),
    Example("nn", "{ val n: String | Null = \"value\"; n.nn }", Set(Rule.Null)),
    Example("volatile", "{ class Cell { @volatile var n = 1 }; new Cell().n }", Set(Rule.Mutable)),
    Example("monitor", "{ val lock = new Object; lock.synchronized(1) }", Set(Rule.Mutable)),
    Example("catchAll", "try 1 catch { case _: Throwable => 0 }", Set(Rule.Catch)),
    Example("reflection", "Class.forName(\"java.lang.String\")", Set(Rule.Reflect)),
    Example("clock", "System.currentTimeMillis()", Set(Rule.Global)),
    Example("out", "println(\"value\")", Set(Rule.Out)),
    Example("sleep", "Thread.sleep(1)", Set(Rule.Sleep, Rule.Thread)),
    Example("thread", "new Thread()", Set(Rule.Thread)),
    Example("carrier", "ScopedValue.newInstance[String]()", Set(Rule.Carrier)),
    Example("file", "{ import java.nio.file.Paths; Paths.get(\"value\") }", Set(Rule.FileSystem)),
    Example("process", "new ProcessBuilder(\"value\")", Set(Rule.Process)),
    Example("network", "{ import java.net.Socket; new Socket() }", Set(Rule.Network)),
    Example("constant", "8080", Set(Rule.Const)),
    Example("cast", "(1: Any).asInstanceOf[Int]", Set(Rule.Cast)),
    Example("typeTest", "(1: Any).isInstanceOf[String]", Set(Rule.Cast))
  ) ++ List("extern", "ignore", "library", "dropVCs", "pure").map { name =>
    Example(
      s"stainless_$name",
      s"{ import stainless.annotation.$name; @$name val n = 1; n }",
      Set(Rule.Verified)
    )
  }

  private val packages = List("org.acme.derivation", "com.histmersion.domain.library.derivation")

  private lazy val support: Path =
    val root = Files.createTempDirectory("histmersion-expansion-support")
    val iron = Files.writeString(
      root.resolve("Iron.scala"),
      "package io.github.iltotore\n\npackage object iron:\n  def assume[A](value: A): A = value\n"
    )
    val sources = packages.zipWithIndex.map { (pkg, index) =>
      val methods = examples.map { example =>
        s"  inline def ${example.name}: Any = $${ ${example.name}Impl }\n" +
          s"  private def ${example.name}Impl(using Quotes): Expr[Any] = '{ ${example.body} }\n" +
          s"  inline def ${example.name}InLambda: Any = $${ ${example.name}InLambdaImpl }\n" +
          s"  private def ${example.name}InLambdaImpl(using Quotes): Expr[Any] = '{ Option(1).map(_ => ${example.body}) }\n"
      }.mkString
      val source = Files.writeString(
        root.resolve(s"Generated$index.scala"),
        s"package $pkg\n\nimport scala.quoted.*\n\nobject Generated:\n" + methods +
          "  inline def strict(value: Any): Any = value\n" +
          "  inline def byName(value: => Any): Any = value\n" +
          "  inline def substituted(inline value: Any): Any = value\n" +
          "  inline def nested(inline value: Any): Any = substituted(value)\n" +
          "  inline def spliced(inline value: Any): Any = ${ splicedImpl('value) }\n" +
          "  private def splicedImpl(value: Expr[Any])(using Quotes): Expr[Any] = '{ $value }\n" +
          "  inline def wrapped(inline value: Any): Any = ${ wrappedImpl('value) }\n" +
          "  private def wrappedImpl(value: Expr[Any])(using Quotes): Expr[Any] = '{ (() => $value)() }\n" +
          "  inline def inlineNull: Any = null\n" +
          "  inline def inlineUnchecked(value: Any): Any = (value: @unchecked) match { case _: Int => 1 }\n" +
          "  inline def inlineVerified: Any = List(1).size\n" +
          "  inline def messageBranch(value: Throwable): Boolean = value.getMessage == \"value\"\n"
      )
      source
    }
    val output = Files.createTempDirectory("histmersion-expansion-classes")
    assertEquals(Probe(flags, classpath).errorsInto(output, iron :: sources), Nil)
    output

  private def check(source: String, expected: Set[Rule])(using munit.Location): Unit =
    val errors = probe.withClasspath(support).errors(placement, Map("src/main/scala/A.scala" -> (header + source)))
    val found = errors.flatMap(ruleId.findAllMatchIn(_).map(_.group(1))).toSet
    assertEquals(found, expected.map(_.id), errors.mkString("\n"))
    assertEquals(errors.filterNot(ruleId.findFirstIn(_).isDefined), Nil)
    if expected.size == 1 && expected.contains(Rule.Cast) then assertEquals(errors.size, 1, errors.mkString("\n"))

  for example <- examples do
    test(s"${example.name}: written code retains its rule ids"):
      check(s"final class A:\n  def value: Any = ${example.body}\n", example.rules)

    test(s"${example.name}: written code inside a lambda retains its rule ids"):
      check(s"final class A:\n  def value: Any = Option(1).map(_ => ${example.body})\n", example.rules)

    for pkg <- packages do
      test(s"${example.name}: a macro from $pkg may emit it"):
        check(
          s"import $pkg.Generated\n\nfinal class A:\n  def value: Any = Generated.${example.name}\n",
          Set.empty
        )

      test(s"${example.name}: a macro from $pkg may emit it inside a lambda"):
        check(
          s"import $pkg.Generated\n\nfinal class A:\n  def value: Any = Generated.${example.name}InLambda\n",
          Set.empty
        )

  for
    pkg <- packages
    method <- List("strict", "byName", "substituted", "nested", "spliced", "wrapped")
    example <- examples.filter(example =>
      Set("unchecked", "nullLiteral", "clock", "cast", "typeTest").contains(example.name)
    )
  do
    test(s"${example.name}: a written argument to $pkg.$method is checked"):
      check(
        s"import $pkg.Generated\n\nfinal class A:\n  def value: Any = Generated.$method(${example.body})\n",
        example.rules
      )

  for pkg <- packages do
    test(s"inline bodies from $pkg are expansions too"):
      check(
        s"import $pkg.Generated\n\nfinal class A:\n  def empty: Any = Generated.inlineNull\n" +
          "  def value: Any = Generated.inlineUnchecked(1)\n",
        Set.empty
      )

  test("a type test the compiler synthesizes is not judged, outside a lambda or inside one"):
    check(
      "import scala.reflect.Typeable\n\nfinal class A:\n" +
        "  def value(raw: Any): Option[String] = summon[Typeable[String]].unapply(raw)\n" +
        "  def values(raws: List[Any]): List[Option[String]] = raws.map(raw => summon[Typeable[String]].unapply(raw))\n",
      Set.empty
    )

  test("a context function's written body is checked"):
    check("final class A:\n  def value: String ?=> Any = null\n", Set(Rule.Null))

  test("an inline definition in our own source is checked"):
    check("final class A:\n  inline def value: Any = null\n", Set(Rule.Null))

  test("a macro definition in our own source is checked"):
    check(
      "import scala.quoted.*\n\nfinal class A:\n  def value(using Quotes): Expr[Any] = '{ (1: @unchecked) }\n",
      Set(Rule.Suppress)
    )

  test("E-VERIFIED checks written containers and skips containers in expansions"):
    val verified = Placement("library", "verified", List("com.histmersion.domain.library.verified"))
    val verifiedHeader = "package com.histmersion.domain.library.verified\n\n"
    val source = "object A:\n  private def value: Any = "
    val compiler = probe.withClasspath(support)
    val errors = compiler.errors(verified, Map("A.scala" -> (verifiedHeader + source + "List(1).size\n")))
    assert(errors.nonEmpty)
    assert(errors.forall(_.contains(Rule.Verified.id)), errors.mkString("\n"))
    for
      pkg <- packages
      method <- List("inlineVerified", "stainless_extern", "stainless_ignore", "stainless_dropVCs")
    do
      assertEquals(
        compiler.errors(
          verified,
          Map("A.scala" -> (verifiedHeader + s"import $pkg.Generated\n\n" + source + s"Generated.$method\n"))
        ),
        Nil
      )

  test("E-TEXTBRANCH searches written conditions without entering expanded implementation"):
    check(
      "final class A:\n  def value(error: Throwable): Any = if error.getMessage == \"value\" then 1 else 0\n",
      Set(Rule.External, Rule.TextBranch)
    )
    for pkg <- packages do
      check(
        s"import $pkg.Generated\n\nfinal class A:\n" +
          "  def value(error: Throwable): Any = if Generated.messageBranch(error) then 1 else 0\n",
        Set.empty
      )
