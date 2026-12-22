package com.histmersion
package enforcement.rules

final class RulesSuite extends munit.FunSuite:
  private val probe =
    Probe.withPlugin(
      sys.props("histmersion.rules.plugin"),
      sys.props("histmersion.classpath"),
      List("-source:future", "-language:experimental.captureChecking")
    )
  private val ruleId = """\[(E-[A-Z]+(?:-[A-Z]+)*)\]""".r

  private val model = Placement("library", "model", List("com.histmersion.domain.library"))
  private val infra = Placement("library", "infra", List("com.histmersion.domain.library"))
  private val wire = Placement("library", "wire", List("com.histmersion.api.library"))
  private val runtime = Placement("util.runtime", "model", List("com.histmersion.util.runtime"))
  private val verified = Placement("library", "verified", List("com.histmersion.domain.library.verified"))
  private val header = "package com.histmersion.domain.library.sources\n\n"
  private val stainlessProbe = probe.withClasspath(java.nio.file.Path.of(sys.props("histmersion.stainless")))
  private val verifiedHeader =
    "package com.histmersion.domain.library.verified\n\nimport stainless.lang.*\nimport stainless.lang.StaticChecks.*\n\n"

  private def file(text: String): Map[String, String] = Map("src/main/scala/A.scala" -> text)

  private def outcome(placement: Placement, sources: Map[String, String], expected: Set[String])(using
      munit.Location
  ): Unit = outcomeWith(probe, placement, sources, expected)

  private def supported(support: Map[String, String]): Probe =
    val root = java.nio.file.Files.createTempDirectory("rules-support-src")
    val paths = support.toList.map { (relative, text) =>
      val path = root.resolve(relative)
      java.nio.file.Files.createDirectories(path.getParent)
      java.nio.file.Files.writeString(path, text)
    }
    val output = java.nio.file.Files.createTempDirectory("rules-support")
    assertEquals(Probe(List("-source:future"), sys.props("histmersion.classpath")).errorsInto(output, paths), Nil)
    probe.withClasspath(output)

  private def outcomeWith(
      probe: Probe,
      placement: Placement,
      sources: Map[String, String],
      expected: Set[String]
  )(using munit.Location): Unit =
    val errors = probe.errors(placement, sources)
    val found = errors.flatMap(ruleId.findAllMatchIn(_).map(_.group(1))).toSet
    assertEquals(found, expected, errors.mkString("\n"))
    if expected.nonEmpty then assertEquals(errors.filterNot(ruleId.findFirstIn(_).isDefined), Nil)

  private def refuses(rule: Rule, placement: Placement, sources: Map[String, String])(using munit.Location): Unit =
    outcome(placement, sources, Set(rule.id))

  private def admits(placement: Placement, sources: Map[String, String])(using munit.Location): Unit =
    outcome(placement, sources, Set.empty)
    assertEquals(probe.errors(placement, sources), Nil)

  test("E-SUPPRESS: @nowarn, and a formatter switch"):
    refuses(Rule.Suppress, infra, file(header + "import scala.annotation.nowarn\n\n@nowarn final class A\n"))
    refuses(Rule.Suppress, infra, file(header + "// scalafmt: off\nfinal class A\n"))
    refuses(Rule.Suppress, infra, file(header + "import scala.language.unsafeNulls\nfinal class A\n"))
    admits(infra, file(header + "final class A\n"))

  test("E-SUPPRESS: only generated plugin-api main placement may assume safety"):
    val source = "package com.histmersion.plugin.api\n\nimport scala.caps.assumeSafe\n\n@assumeSafe object Trusted\n"
    val api = Placement("plugin-api", "plugin-api", List("com.histmersion.plugin.api"))
    admits(api, file(source))
    refuses(Rule.Suppress, api, Map("src/test/scala/Trusted.scala" -> source))
    refuses(Rule.Suppress, api.copy(configuration = "test"), file(source))
    refuses(Rule.Suppress, api.copy(configuration = ""), file(source))
    refuses(Rule.Suppress, api.copy(area = "plugins-fetchers", part = "plugin"), file(source))
    refuses(Rule.Suppress, api.copy(area = "upstreams-openalex", part = "upstream"), file(source))
    refuses(Rule.Suppress, infra, file(header + "import scala.caps.assumeSafe\n\n@assumeSafe object Trusted\n"))

  test("E-SUPPRESS: safe compiler markers are not written annotations"):
    val safe = Probe(probe.options :+ "-language:experimental.safe", probe.classpath)
    val plugin = Placement("plugins-fetchers", "plugin", List("com.histmersion.plugins.fetchers"))
    val api = Placement("plugin-api", "plugin-api", List("com.histmersion.plugin.api"))
    val plain = "package com.histmersion.plugins.fetchers\n\nfinal class A:\n  def read: String = \"value\"\n"
    assertEquals(safe.errors(plugin, file(plain)), Nil)
    val written = "import scala.caps.assumeSafe\n\n@assumeSafe final class A\n"
    for
      placement <- List(plugin, api)
      configuration <- List("main", "test")
    do
      val source = s"package ${placement.roots.head}\n\n" + written
      val sources = Map(s"src/$configuration/scala/A.scala" -> source)
      val located = placement.copy(configuration = configuration)
      if placement.area == api.area && configuration == "main" then admits(located, sources)
      else refuses(Rule.Suppress, located, sources)
      val errors = safe.errors(located, sources)
      assert(errors.exists(_.contains("@assumeSafe cannot be used in safe mode")), errors.mkString("\n"))

  test("E-COMMENT: any comment, Scaladoc outside the public API modules included"):
    refuses(Rule.Comment, infra, file(header + "final class A // why\n"))
    refuses(Rule.Comment, infra, file(header + "/** docs */\nfinal class A\n"))
    admits(
      Placement("plugin-api", "plugin-api", List("com.histmersion.plugin.api")),
      file("package com.histmersion.plugin.api.x\n\n/** What a plugin sees. */\nfinal class A\n")
    )

  test("E-PKG: packages outside the project's roots, buckets, verified packages and no package"):
    refuses(Rule.Package, infra, file("package com.histmersion.domain.research\n\nfinal class A\n"))
    refuses(
      Rule.Package,
      Placement("x", "infra", List("com.histmersion")),
      file("package com.histmersion\n\nfinal class A\n")
    )
    refuses(Rule.Package, infra, file("package com.histmersion.domain.library.verified\n\nfinal class A\n"))
    refuses(Rule.Package, infra, file("final class A\n"))
    admits(infra, file("package com.histmersion.domain.library.sources.stored\n\nfinal class A\n"))

  test("E-ONETYPE: two top-level types in a file; a companion, a newtype alias and sealed cases are one"):
    refuses(Rule.OneType, infra, file(header + "final class A\nfinal class B\n"))
    admits(infra, file(header + "final class A\nobject A\n"))
    admits(infra, file(header + "sealed trait A\nfinal class B extends A\nfinal class C extends A\n"))
    admits(infra, file(header + "type A = A.T\nobject A:\n  opaque type T = Int\n"))

  test("E-HELPER: helper objects and free-standing functions"):
    refuses(Rule.Helper, infra, file(header + "object SourceUtils\n"))
    refuses(Rule.Helper, infra, file(header + "def shorten(): Unit = ()\n"))
    refuses(
      Rule.Helper,
      infra,
      Map(
        "src/main/scala/A.scala" -> (header + "final class Source\n"),
        "src/main/scala/B.scala" -> (header + "object Sources\n")
      )
    )
    admits(infra, file(header + "object SourceRepo\n"))

  test("E-MAIN: def main in an object, @main outside entry projects"):
    refuses(Rule.Main, infra, file(header + "object A:\n  def main(args: Array[String]): Unit = ()\n"))
    refuses(Rule.Main, infra, file(header + "@main def run(): Unit = ()\n"))
    admits(
      Placement("server", "client", List("com.histmersion.server")),
      file("package com.histmersion.server.x\n\n@main def histmersionServer(): Unit = ()\n")
    )

  test("E-PRIMITIVE: a public model signature with a primitive"):
    refuses(Rule.Primitive, model, file(header + "final class A:\n  def name: String = \"a\"\n"))
    admits(
      model,
      file(
        header + "final class A:\n  private def name: String = \"a\"\n  def same(other: A): A = if name.isEmpty then other else this\n"
      )
    )
    admits(infra, file(header + "final class A:\n  def name: String = \"a\"\n"))

  test("E-CLIENT: a client newtype that checks"):
    val kernel = "package com.histmersion.kernel\n\ntrait Newtype[A, C]\n"
    val iron = "package io.github.iltotore.iron.constraint.any\n\nfinal class Pure\n"
    val constraint = "package io.github.iltotore.iron.constraint.any\n\nfinal class Positive\n"
    val roots = Placement(
      "library",
      "wire",
      List("com.histmersion.api.library", "com.histmersion.kernel", "io.github.iltotore.iron")
    )
    val shared =
      Map("src/main/scala/K.scala" -> kernel, "src/main/scala/P.scala" -> iron, "src/main/scala/Q.scala" -> constraint)
    refuses(
      Rule.Client,
      roots,
      shared + ("src/main/scala/A.scala" -> "package com.histmersion.api.library.x\n\nimport com.histmersion.kernel.Newtype\nimport io.github.iltotore.iron.constraint.any.Positive\n\nobject Count extends Newtype[Int, Positive]\n")
    )
    admits(
      roots,
      shared + ("src/main/scala/A.scala" -> "package com.histmersion.api.library.x\n\nimport com.histmersion.kernel.Newtype\nimport io.github.iltotore.iron.constraint.any.Pure\n\nobject Count extends Newtype[Int, Pure]\n")
    )

  test("E-DERIVE: .derived outside a derives clause, an upstream derivation"):
    val typeClass = header + "trait Show[A]\nobject Show:\n  def derived[A]: Show[A] = new Show[A] {}\n"
    refuses(
      Rule.Derive,
      infra,
      Map(
        "src/main/scala/S.scala" -> typeClass,
        "src/main/scala/B.scala" -> (header + "final class B\nobject B:\n  given Show[B] = Show.derived\n")
      )
    )
    admits(
      infra,
      Map("src/main/scala/S.scala" -> typeClass, "src/main/scala/B.scala" -> (header + "final class B derives Show\n"))
    )

  test("E-COPY: .copy on our case classes"):
    refuses(
      Rule.Copy,
      infra,
      file(header + "final case class A(x: Int)\nobject A:\n  def reset(a: A): A = a.copy(x = 0)\n")
    )
    admits(infra, file(header + "final case class A(x: Int)\nobject A:\n  def reset(a: A): A = A(a.x - a.x)\n"))

  test("E-FOLD: a fold that rebuilds a record per element"):
    refuses(
      Rule.Fold,
      infra,
      file(
        header + "object A:\n  def sum(xs: List[Int]): (Int, Int) = xs.foldLeft((0, 0))((acc, x) => (acc._1 + x, acc._2))\n"
      )
    )
    admits(infra, file(header + "object A:\n  def sum(xs: List[Int]): Int = xs.foldLeft(0)(_ + _)\n"))

  test("E-CANEQUAL: a hand-written CanEqual"):
    refuses(
      Rule.CanEqual,
      infra,
      file(header + "final class A\nobject A:\n  given CanEqual[A, A] = CanEqual.canEqualAny\n")
    )
    admits(infra, file(header + "final case class A(x: Int) derives CanEqual\n"))
    admits(infra, file(header + "final class B[+T](val t: T) derives CanEqual\n"))

  test("E-EMPTY: getOrElse(\"\")"):
    refuses(Rule.Empty, infra, file(header + "object A:\n  def name(o: Option[String]): String = o.getOrElse(\"\")\n"))
    admits(infra, file(header + "object A:\n  def name(o: Option[String]): String = o.getOrElse(\"anonymous\")\n"))

  test("E-DEFAULT: a default argument in a wire record"):
    val wireHeader = "package com.histmersion.api.library.sources\n\n"
    refuses(
      Rule.Default,
      wire,
      file(wireHeader + "final case class A(x: A.N = A.N())\nobject A:\n  final case class N()\n")
    )
    admits(wire, file(wireHeader + "final case class A(x: A.N)\nobject A:\n  final case class N()\n"))

  test("E-GLOBAL: the clock, the environment, the default locale"):
    refuses(Rule.Global, infra, file(header + "object A:\n  def now(): Long = System.currentTimeMillis()\n"))
    refuses(Rule.Global, infra, file(header + "object A:\n  def low(s: String): String = s.toLowerCase()\n"))
    admits(
      infra,
      file(header + "import java.util.Locale\n\nobject A:\n  def low(s: String): String = s.toLowerCase(Locale.ROOT)\n")
    )

  test("E-WILDCARD: case _ on our sealed types"):
    val source = "final class A\nobject A:\n  enum E:\n    case X, Y\n  def f(e: E): Unit = e match\n"
    refuses(Rule.Wildcard, infra, file(header + source + "    case E.X => ()\n    case _ => ()\n"))
    admits(infra, file(header + source + "    case E.X => ()\n    case E.Y => ()\n"))

  test("E-SERVICE: a service without its twins"):
    refuses(Rule.Service, infra, file(header + "trait SourceService\n"))
    admits(
      infra,
      file(
        header + "trait SourceService\nobject SourceService:\n  private final class Implementation extends SourceService\n  final class InMemory extends SourceService\n"
      )
    )

  test("E-ASSUME: an unchecked refinement outside the kernel"):
    val iron = "package io.github.iltotore\n\npackage object iron:\n  extension (x: Int) def assume: Int = x\n"
    val roots = Placement("library", "infra", List("com.histmersion.domain.library", "io.github.iltotore.iron"))
    refuses(
      Rule.Assume,
      roots,
      Map(
        "src/main/scala/I.scala" -> iron,
        "src/main/scala/A.scala" -> (header + "import io.github.iltotore.iron.assume\n\nobject A:\n  def f(x: Int): Int = x.assume\n")
      )
    )

  test("E-CONST: a large number or a URL in code"):
    refuses(Rule.Const, infra, file(header + "object A:\n  def port(): Int = 8080\n"))
    refuses(Rule.Const, infra, file(header + "object A:\n  def home(): String = \"https://example.org\"\n"))
    admits(infra, Map("src/test/scala/A.scala" -> (header + "object A:\n  def port(): Int = 8080\n")))

  test("E-CONST: only the format kind admits binary format constants, with other rules active"):
    val format = Placement("boundary-raster", "format", List("com.histmersion.kernel.boundary.raster"))
    val boundaryHeader = "package com.histmersion.kernel.boundary.raster\n\n"
    val source = file(boundaryHeader + "final class A:\n  def number(): Int = 8080\n")
    admits(format, source)
    refuses(Rule.Const, format.copy(part = "boundary"), source)
    refuses(Rule.Const, format.copy(part = "infra"), source)
    for literal <- List("4096", "0x1e35a7bd", "33550", "33922", "34735", "42113") do
      admits(format, file(boundaryHeader + s"final class A:\n  def number(): Int = $literal\n"))
    refuses(Rule.Mutable, format, file(boundaryHeader + "final class A:\n  var number: Int = 1\n"))

  test("E-STYLE: a colour literal in the page's code"):
    val page = Placement("web", "client", List("com.histmersion.web"))
    val pageHeader = "package com.histmersion.web.shell\n\n"
    refuses(Rule.Style, page, file(pageHeader + "object A:\n  def shade(): Any = \"#1f2433\"\n"))
    refuses(Rule.Style, page, file(pageHeader + "object A:\n  def shade(): Any = \"rgba(0, 0, 0, 0.5)\"\n"))
    admits(page, file(pageHeader + "object A:\n  def label(): Any = \"#1 of 3\"\n"))
    admits(infra, file(header + "object A:\n  def shade(): Any = \"#1f2433\"\n"))

  test("E-CLASSTEXT: class text in an html literal, Laminar's class key outside web-kernel, a case from a number"):
    val page = Placement("web", "client", List("com.histmersion.web"))
    val kernel = Placement("web-kernel", "runtime", List("com.histmersion.web.kernel"))
    def refusesWith(probe: Probe, placement: Placement, sources: Map[String, String]): Unit =
      outcomeWith(probe, placement, sources, Set(Rule.ClassText.id))
    def admitsWith(probe: Probe, placement: Placement, sources: Map[String, String]): Unit =
      assertEquals(probe.errors(placement, sources), Nil)
    val htmlProbe = supported(
      Map(
        "Html.scala" -> ("package com.histmersion.api.kernel\n\nfinal case class Html(markup: String)\n\nobject Html:\n" +
          "  extension (context: StringContext) def html(splices: String*): Html = Html(context.s(splices*))\n")
      )
    )
    def shown(body: String): Map[String, String] = file(
      "package com.histmersion.web.shell\n\nimport com.histmersion.api.kernel.Html\nimport com.histmersion.api.kernel.Html.html\n\n" +
        s"object A:\n  def shown(text: String): Html = $body\n"
    )
    refusesWith(htmlProbe, page, shown("html\"\"\"<p class=\"lead\">$text</p>\"\"\""))
    refusesWith(htmlProbe, page, shown("html\"\"\"<p CLASS = 'lead'>$text</p>\"\"\""))
    admitsWith(htmlProbe, page, shown("html\"\"\"<p data-class=\"lead\">$text</p>\"\"\""))
    admitsWith(htmlProbe, page, shown("html\"<p>$text</p>\""))
    val surface = Placement("library", "surface", List("com.histmersion.domain.library"))
    def drawn(path: String): Map[String, String] = Map(
      path -> ("package com.histmersion.domain.library.page\n\nimport com.histmersion.api.kernel.Html\n" +
        "import com.histmersion.api.kernel.Html.html\n\nobject A:\n  def shown: Html = html\"\"\"<p class=\"lead\">x</p>\"\"\"\n")
    )
    refusesWith(htmlProbe, surface, drawn("src/main/scala/A.scala"))
    admitsWith(htmlProbe, surface, drawn("src/test/scala/A.scala"))
    val keyProbe = supported(
      Map(
        "Keys.scala" -> ("package com.raquo.laminar.defs.complex\n\nfinal class CompositeKey:\n" +
          "  def apply(items: String): String = items\n\ntrait ComplexHtmlKeys:\n  val cls: CompositeKey = CompositeKey()\n")
      )
    )
    def keyed(pkg: String, body: String): Map[String, String] = file(
      s"package $pkg\n\nimport com.raquo.laminar.defs.complex.ComplexHtmlKeys\n\n" +
        s"final class A(keys: ComplexHtmlKeys):\n  def written(name: String): String = $body\n"
    )
    refusesWith(keyProbe, page, keyed("com.histmersion.web.shell", "keys.cls(name)"))
    refusesWith(keyProbe, kernel, keyed("com.histmersion.web.kernel.markup", "keys.cls(\"btn\")"))
    admitsWith(keyProbe, kernel, keyed("com.histmersion.web.kernel.markup", "keys.cls(name)"))
    val enumProbe = supported(
      Map(
        "Class.scala" -> ("package com.histmersion.web.kernel.style\n\nenum Class(val name: String) derives CanEqual:\n" +
          "  case Btn extends Class(\"btn\")\n")
      )
    )
    def picked(body: String): Map[String, String] = file(
      s"package com.histmersion.web.shell\n\nimport com.histmersion.web.kernel.style.Class\n\nobject A:\n  def picked(): Class = $body\n"
    )
    refusesWith(enumProbe, page, picked("Class.fromOrdinal(0)"))
    refusesWith(enumProbe, page, picked("Class.valueOf(\"Btn\")"))
    admitsWith(enumProbe, page, picked("Class.Btn"))

  test("an html literal writes a class when a class attribute is assigned"):
    assert(TypedRules.writesClass("<div class=\""))
    assert(TypedRules.writesClass("<div\nclass ="))
    assert(!TypedRules.writesClass("<div data-class=\""))
    assert(!TypedRules.writesClass("a class of its own"))

  test("a colour is a hex triple, quadruple, sextuple or octuple, or a colour function"):
    assert(TypedRules.colour("#abc"))
    assert(TypedRules.colour("#AABBCCDD"))
    assert(TypedRules.colour(" oklch(0.7 0.1 200) "))
    assert(!TypedRules.colour("#abcde"))
    assert(!TypedRules.colour("#issue"))
    assert(!TypedRules.colour("rgb"))

  test("E-THREAD: threads outside util.runtime"):
    refuses(Rule.Thread, infra, file(header + "object A:\n  def t(): Unit = new Thread().start()\n"))
    admits(
      runtime,
      file("package com.histmersion.util.runtime.x\n\nobject A:\n  def t(): Unit = new Thread().start()\n")
    )

  test("E-CARRIER: a binding that crosses threads, everywhere"):
    refuses(
      Rule.Carrier,
      infra,
      file(header + "object A:\n  def t(): Boolean = ScopedValue.newInstance[String]().isBound\n")
    )
    refuses(
      Rule.Carrier,
      runtime,
      file(
        "package com.histmersion.util.runtime.x\n\nobject A:\n  def t(): Unit = new InheritableThreadLocal[String]()\n"
      )
    )
    refuses(
      Rule.Carrier,
      infra,
      Map("src/test/scala/A.scala" -> (header + "object A:\n  def t(): Unit = new InheritableThreadLocal[String]()\n"))
    )
    admits(
      runtime,
      file("package com.histmersion.util.runtime.x\n\nobject A:\n  def t(): Unit = new ThreadLocal[String]()\n")
    )

  test("E-SLEEP: sleeping"):
    refuses(
      Rule.Sleep,
      runtime,
      file("package com.histmersion.util.runtime.x\n\nobject A:\n  def t(): Unit = Thread.sleep(1)\n")
    )

  test("E-CATCH: a catch case every Throwable matches, after other cases or guarded, outside boundary-faults"):
    def attempt(cases: String): String =
      header + "import scala.util.control.NonFatal\n\nobject A:\n  def t(work: () => Unit): Boolean =\n" +
        "    try\n      work()\n      true\n    catch\n" + cases
    refuses(Rule.Catch, infra, file(attempt("      case NonFatal(_)  => false\n      case _: Throwable => false\n")))
    refuses(Rule.Catch, infra, file(attempt("      case fatal: Throwable if !NonFatal(fatal) => false\n")))
    refuses(Rule.Catch, infra, file(attempt("      case _ => false\n")))
    refuses(Rule.Catch, infra, file(attempt("      case failure => NonFatal(failure)\n")))
    refuses(Rule.Catch, infra, file(attempt("      case _: Any => false\n")))
    admits(infra, file(attempt("      case NonFatal(_) => false\n")))
    admits(infra, file(attempt("      case _: InterruptedException => false\n      case _: Exception => false\n")))
    admits(
      Placement("boundary-faults", "boundary", List("com.histmersion.kernel.boundary.faults")),
      file(
        "package com.histmersion.kernel.boundary.faults\n\nobject A:\n  def t(work: () => Unit): Boolean =\n" +
          "    try\n      work()\n      true\n    catch\n      case _: Throwable => false\n"
      )
    )

  test("E-CLOSEABLE: a public method handing out a resource"):
    refuses(Rule.Closeable, infra, file(header + "object A:\n  def open(): AutoCloseable = () => ()\n"))
    refuses(
      Rule.Closeable,
      infra,
      Map(
        "src/main/scala/Opener.scala" -> (header + "trait Opener:\n  def open(): AutoCloseable\n"),
        "src/main/scala/A.scala" -> (header + "final class A extends Opener:\n  def open(): AutoCloseable = () => ()\n")
      )
    )
    admits(
      infra,
      file(
        header + "import java.io.{Reader, StringReader}\nimport java.util.concurrent.Callable\n\nfinal private class A extends Callable[Reader]:\n  def call(): Reader = StringReader(\"\")\n"
      )
    )

  test("E-MUTABLE: a mutable field, @volatile, synchronized"):
    refuses(Rule.Mutable, infra, file(header + "final class A:\n  private var x = 1\n  def get(): Int = x\n"))
    admits(infra, file(header + "final class A:\n  def get(): Int =\n    var x = 1\n    x += 1\n    x\n"))

  test("E-FS, E-PROC, E-NET, E-REFLECT, E-OUT, E-CIRCE"):
    refuses(
      Rule.FileSystem,
      infra,
      file(header + "import java.nio.file.Paths\n\nobject A:\n  def p(): Any = Paths.get(\"a\")\n")
    )
    refuses(Rule.Process, infra, file(header + "object A:\n  def p(): Any = new ProcessBuilder(\"ls\")\n"))
    refuses(
      Rule.Network,
      infra,
      file(header + "import java.net.ServerSocket\n\nobject A:\n  def p(): Any = new ServerSocket()\n")
    )
    refuses(Rule.Reflect, infra, file(header + "object A:\n  def p(): Any = Class.forName(\"a\")\n"))
    refuses(Rule.Out, infra, file(header + "object A:\n  def p(): Unit = println(\"a\")\n"))
    val circe = "package io.circe\n\nfinal class Json\n"
    val roots = Placement("library", "infra", List("com.histmersion.domain.library", "io.circe"))
    refuses(
      Rule.Circe,
      roots,
      Map(
        "src/main/scala/C.scala" -> circe,
        "src/main/scala/A.scala" -> (header + "import io.circe.Json\n\nobject A:\n  def p(): Any = new Json\n")
      )
    )

  test("E-INIT: a top-level object's val that runs code"):
    refuses(Rule.Init, infra, file(header + "object Registry:\n  val entries: List[Int] = List(1, 2).map(_ + 1)\n"))
    admits(
      infra,
      file(
        header + "object Registry:\n  val first: Int = 1\n  val label: Registry.Label = Registry.Label(first)\n  final case class Label(value: Int)\n"
      )
    )
    admits(
      infra,
      file(
        header + "enum Mode derives CanEqual:\n  case Manual, Auto\n\nobject Mode:\n  def configured(auto: Mode): Mode = auto\n"
      )
    )
    refuses(
      Rule.Init,
      infra,
      file(
        header + "enum Mode derives CanEqual:\n  case Manual, Auto\n\nobject Mode:\n  val chosen: List[Mode] = List(Manual).map(identity)\n"
      )
    )

  test("E-ARG: arguments of one type, and Boolean literals, passed by name"):
    val period = "final case class Period(start: Int, end: Int)\nobject Period:\n"
    refuses(Rule.Arg, infra, file(header + period + "  def of(): Period = Period(1, 2)\n"))
    admits(infra, file(header + period + "  def of(): Period = Period(start = 1, end = 2)\n"))
    refuses(
      Rule.Arg,
      infra,
      file(
        header + "object Gate:\n  def open(force: Boolean): Int = if force then 1 else 0\n  def run(): Int = open(true)\n"
      )
    )
    admits(
      infra,
      file(
        header + "object Gate:\n  def open(force: Boolean): Int = if force then 1 else 0\n  def run(): Int = open(force = true)\n"
      )
    )

  test("E-ARG: an argument written inside a lambda is judged, a default the compiler fills in is not"):
    val period = "final case class Period(start: Int = 0, end: Int = 0)\nobject Period:\n"
    refuses(
      Rule.Arg,
      infra,
      file(header + period + "  def of(starts: List[Int]): List[Period] = starts.map(start => Period(start, 2))\n")
    )
    admits(
      infra,
      file(header + period + "  def of(starts: List[Int]): List[Period] = starts.map(_ => Period())\n")
    )
    admits(infra, file(header + period + "  def of(): Period = Period(start = 1)\n"))

  test("E-PREFIX: a property named with its entity's prefix beside the entity"):
    val source = Map("src/main/scala/S.scala" -> (header + "final class Source\n"))
    refuses(Rule.Prefix, infra, source + ("src/main/scala/T.scala" -> (header + "final class SourceStatus\n")))
    admits(
      infra,
      source + ("src/main/scala/T.scala" -> (header + "trait SourceService\nobject SourceService:\n  private final class Implementation extends SourceService\n  final class InMemory extends SourceService\n"))
    )

  test("E-FQN and E-ALIAS: a fully qualified reference, an alias of a same-named type"):
    refuses(Rule.Fqn, infra, file(header + "object A:\n  def zero(): Any = java.time.Duration.ZERO\n"))
    admits(infra, file(header + "import java.time.Duration\n\nobject A:\n  def zero(): Any = Duration.ZERO\n"))
    refuses(
      Rule.Alias,
      infra,
      file(header + "import java.time.Duration as Span\n\nobject A:\n  type Duration = Span\n")
    )
    admits(infra, file(header + "type Title = Title.T\nobject Title:\n  opaque type T = Int\n"))

  test("E-ALIAS: an export of another package's type is refused with advice to import it, never to export it"):
    val sources = Map(
      "src/main/scala/R.scala" -> "package com.histmersion.domain.library.citations\n\nobject Reference:\n  enum Kind:\n    case Source\n",
      "src/main/scala/A.scala" -> (header + "import com.histmersion.domain.library.citations.Reference\n\nobject Target:\n  export Reference.Kind\n")
    )
    refuses(Rule.Alias, infra, sources)
    val said = probe.errors(infra, sources).mkString("\n")
    assert(said.contains("re-exports com.histmersion.domain.library.citations.Reference.Kind"), said)
    assert(!said.contains("with export"), said)

  test("E-VERIFIED: Predef's require in a verified part"):
    val source =
      "package com.histmersion.domain.library.verified\n\nobject Bounds:\n  private def check(x: Int): Int =\n    require(x > 0)\n    x\n  def one(): Int = check(1)\n"
    refuses(Rule.Verified, verified, file(source))

  private def verifiedOutcome(body: String, expected: Set[String])(using munit.Location): Unit =
    val errors = stainlessProbe.errors(verified, file(verifiedHeader + body))
    val found = errors.flatMap(ruleId.findAllMatchIn(_).map(_.group(1))).toSet
    assertEquals(found, expected, errors.mkString("\n"))
    assertEquals(errors.filterNot(ruleId.findFirstIn(_).isDefined), Nil)

  private def refusesVerified(body: String)(using munit.Location): Unit = verifiedOutcome(body, Set(Rule.Verified.id))
  private def admitsVerified(body: String)(using munit.Location): Unit = verifiedOutcome(body, Set.empty)

  test("E-VERIFIED: a public function's postcondition is the braced whole body"):
    admitsVerified("object A:\n  def next(a: BigInt): BigInt = {\n    a + 1\n  }.ensuring(r => r > a)\n")
    admitsVerified("object A:\n  def next(a: BigInt): BigInt = { a + 1 }.ensuring(r => r > a)\n")
    admitsVerified(
      "object A:\n  def next(a: BigInt): BigInt = {\n    val b = a + 1\n    b\n  }.ensuring(r => r > a)\n"
    )
    admitsVerified(
      "object A:\n  private def next(a: BigInt): BigInt = a + 1\n  private[verified] def two: BigInt = 2\n"
    )
    refusesVerified("object A:\n  def next(a: BigInt): BigInt = a + 1\n")
    refusesVerified("object A:\n  def next(a: BigInt): BigInt =\n    (a +\n      1).ensuring(r => r > a)\n")
    refusesVerified(
      "object A:\n  def next(a: BigInt): BigInt = {\n    val b = a + 1\n    b.ensuring(r => r > a)\n  }\n"
    )

  test("E-VERIFIED: no ensuring nested, no require in a public function"):
    refusesVerified("object A:\n  private def next(a: BigInt): BigInt = {\n    (a + 1).ensuring(r => r > a) + 1\n  }\n")
    refusesVerified(
      "object A:\n  def next(a: BigInt): BigInt = {\n    require(a > 0)\n    a + 1\n  }.ensuring(r => r > a)\n"
    )
    admitsVerified(
      "object A:\n  private def next(a: BigInt): BigInt = {\n    require(a > 0)\n    a + 1\n  }.ensuring(r => r > a)\n"
    )
    admitsVerified("final case class Positive(value: BigInt):\n  require(value > 0)\n")

  test("E-VERIFIED: forall, old, snapshot and ghost functions only in a specification"):
    refusesVerified(
      "object A:\n  def all(a: BigInt): Boolean = {\n    forall((b: BigInt) => b == b)\n  }.ensuring(r => r)\n"
    )
    admitsVerified(
      "object A:\n  def same(a: BigInt): BigInt = {\n    a\n  }.ensuring(r => forall((b: BigInt) => b == b) && r == a)\n"
    )
    refusesVerified("object A:\n  def same(a: BigInt): BigInt = {\n    snapshot(a)\n  }.ensuring(r => r == a)\n")
    refusesVerified("object A:\n  def same(a: BigInt): BigInt = {\n    old(a)\n  }.ensuring(r => r == a)\n")
    refusesVerified(
      "import stainless.annotation.ghost\n\nobject A:\n  @ghost private def twice(a: BigInt): BigInt = a + a\n" +
        "  def same(a: BigInt): BigInt = {\n    twice(a) - a\n  }.ensuring(r => r == a)\n"
    )
    admitsVerified(
      "import stainless.annotation.ghost\n\nobject A:\n  @ghost private def twice(a: BigInt): BigInt = a + a\n" +
        "  def same(a: BigInt): BigInt = {\n    a\n  }.ensuring(r => twice(r) == a + a)\n"
    )

  test("E-VERIFIED: no scala.Option and no scala.collection in a verified part"):
    refusesVerified(
      "import scala.Option as Maybe\n\nobject A:\n  def none(a: BigInt): Maybe[BigInt] = {\n    Maybe.empty[BigInt]\n  }.ensuring(r => r.isEmpty)\n"
    )
    refusesVerified(
      "object A:\n  def size(a: BigInt): BigInt = {\n    BigInt(List(a).size)\n  }.ensuring(r => r == 1)\n"
    )
    admitsVerified(
      "object A:\n  def none(a: BigInt): Option[BigInt] = {\n    None[BigInt]()\n  }.ensuring(r => r.isEmpty)\n"
    )

  private def capability = "import scala.caps.SharedCapability\n\n"

  test("E-CAPABILITY-MEMBER: a capability exposing a library type capture checking does not see"):
    refuses(
      Rule.CapabilityMember,
      infra,
      file(
        header + capability +
          "final class Session(rows: Iterator[String]) extends SharedCapability:\n  def raw: Iterator[String] = rows\n"
      )
    )
    admits(
      infra,
      file(
        header + capability +
          "final class Session(rows: Iterator[String]) extends SharedCapability:\n  def lines: Iterator[String]^{this} = rows\n  def count: Int = rows.size\n"
      )
    )

  private def kernelModel =
    Placement("library", "model", List("com.histmersion.domain.library", "com.histmersion.domain.kernel"))
  private def io = Map(
    "src/main/scala/Io.scala" -> ("package com.histmersion.domain.kernel.capability\n\n" + capability + "trait Io extends SharedCapability\n"),
    "src/main/scala/Files.scala" -> "package com.histmersion.domain.kernel.capability\n\ntrait Files extends Io\n"
  )

  test("E-IO: an I/O capability in a model part's signature"):
    val rules =
      "import com.histmersion.domain.kernel.capability.Files\n\nfinal class Rules:\n  def save(files: Files): Unit = ()\n"
    refuses(Rule.Io, kernelModel, io + ("src/main/scala/A.scala" -> (header + rules)))
    admits(
      Placement("library", "infra", List("com.histmersion.domain.library", "com.histmersion.domain.kernel")),
      io + ("src/main/scala/A.scala" -> (header + rules))
    )

  test("E-PURE: an impure function parameter of a model part's public method"):
    val title = "src/main/scala/T.scala" -> (header + "final class Title\n")
    refuses(
      Rule.Pure,
      model,
      Map(
        title,
        "src/main/scala/A.scala" -> (header + "final class Rules:\n  def renamed(f: Title => Title): Title = f(Title())\n")
      )
    )
    admits(
      model,
      Map(
        title,
        "src/main/scala/A.scala" -> (header + "final class Rules:\n  def renamed(f: Title -> Title): Title = f(Title())\n")
      )
    )

  private def kernelProblem: (String, String) =
    "src/main/scala/Problem.scala" ->
      "package com.histmersion.domain.kernel.problem\n\ntrait Problem:\n  def outcome: Int\n"
  private def withKernel: Placement =
    Placement("library", "infra", List("com.histmersion.domain.library", "com.histmersion.domain.kernel"))

  test("E-SMART: a case class whose companion parses it keeps its constructor private"):
    refuses(
      Rule.Smart,
      infra,
      file(
        header + "final case class P(start: Int, end: Int)\nobject P:\n" +
          "  def from(start: Int, end: Int): Either[Unit, P] = Either.cond(start <= end, P(start = start, end = end), ())\n"
      )
    )
    admits(
      infra,
      file(
        header + "final case class P private (start: Int, end: Int)\nobject P:\n" +
          "  def from(start: Int, end: Int): Either[Unit, P] = Either.cond(start <= end, new P(start = start, end = end), ())\n"
      )
    )

  test("E-PROBLEM: a problem's case carries no free text"):
    refuses(
      Rule.Problem,
      withKernel,
      Map(
        kernelProblem,
        "src/main/scala/A.scala" -> (header +
          "import com.histmersion.domain.kernel.problem.Problem\n\n" +
          "enum SourceProblem extends Problem:\n  case Broken(reason: String)\n  def outcome: Int = 1\n")
      )
    )
    admits(
      withKernel,
      Map(
        kernelProblem,
        "src/main/scala/A.scala" -> (header +
          "import com.histmersion.domain.kernel.problem.Problem\n\n" +
          "enum SourceProblem extends Problem:\n  case Missing\n  def outcome: Int = 1\n")
      )
    )

  private def kernelFault: (String, String) =
    "src/main/scala/Fault.scala" ->
      ("package com.histmersion.domain.kernel.problem\n\n" +
        "final case class Fault(code: Int) extends Problem:\n  def outcome: Int = 1\n")

  test("E-PROBLEM: a Fault built or constructed outside the kernel's boundaries"):
    val builds = List("Fault(1)", "new Fault(1)")
    builds.foreach { built =>
      refuses(
        Rule.Problem,
        withKernel,
        Map(
          kernelProblem,
          kernelFault,
          "src/main/scala/A.scala" -> (header +
            "import com.histmersion.domain.kernel.problem.Fault\n\n" +
            s"object A:\n  def failed: Fault = $built\n")
        )
      )
    }
    admits(
      Placement(
        "boundary-faults",
        "boundary",
        List("com.histmersion.kernel.boundary.faults", "com.histmersion.domain.kernel")
      ),
      Map(
        kernelProblem,
        kernelFault,
        "src/main/scala/Faults.scala" -> ("package com.histmersion.kernel.boundary.faults\n\n" +
          "import com.histmersion.domain.kernel.problem.Fault\n\n" +
          "object Faults:\n  def failed: Fault = Fault(1)\n")
      )
    )

  test("E-NONEMPTY: .head on a List or a Vector"):
    refuses(Rule.NonEmpty, infra, file(header + "object A:\n  def first(xs: List[Int]): Int = xs.head\n"))
    refuses(Rule.NonEmpty, infra, file(header + "object A:\n  def first(xs: Vector[Int]): Int = xs.head\n"))
    admits(infra, file(header + "object A:\n  def first(xs: List[Int]): Option[Int] = xs.headOption\n"))

  test("E-VOCAB: an object of string constants; an enum spliced into text"):
    refuses(Rule.Vocab, infra, file(header + "object Kinds:\n  val Book = \"book\"\n  val Paper = \"paper\"\n"))
    refuses(
      Rule.Vocab,
      infra,
      Map(
        "src/main/scala/Kind.scala" -> (header + "enum Kind:\n  case Book, Paper\n"),
        "src/main/scala/A.scala" -> (header + "final class A:\n  def text(kind: Kind): String = s\"a $kind\"\n")
      )
    )
    admits(
      infra,
      Map(
        "src/main/scala/Kind.scala" -> (header + "enum Kind(val wire: String):\n  case Book extends Kind(\"book\")\n"),
        "src/main/scala/A.scala" -> (header + "final class A:\n  def text(kind: Kind): String = s\"a ${kind.wire}\"\n")
      )
    )

  private def wordingSource: (String, String) =
    "src/main/scala/Wording.scala" ->
      "package com.histmersion.api.kernel\n\ntrait Wording[P]:\n  def sentence(problem: P): String\n"
  private def withWording: Placement =
    Placement("library", "infra", List("com.histmersion.domain.library", "com.histmersion.api.kernel"))

  test("E-TEXTBRANCH: a branch on a Wording's sentence"):
    refuses(
      Rule.TextBranch,
      withWording,
      Map(
        wordingSource,
        "src/main/scala/A.scala" -> (header + "import com.histmersion.api.kernel.Wording\n\n" +
          "final class A:\n  def missing(w: Wording[Int]): Boolean =\n" +
          "    if w.sentence(1).startsWith(\"no\") then true else false\n")
      )
    )
    admits(
      withWording,
      Map(
        wordingSource,
        "src/main/scala/A.scala" -> (header + "import com.histmersion.api.kernel.Wording\n\n" +
          "final class A:\n  def text(w: Wording[Int]): String = w.sentence(1)\n")
      )
    )

  test("E-EXTERNAL: getMessage outside the kernel"):
    refuses(
      Rule.External,
      infra,
      file(header + "object A:\n  def text(e: Exception): Option[String] = Option(e.getMessage)\n")
    )
    admits(
      Placement("boundary-json", "boundary", List("com.histmersion.kernel.boundary.json")),
      file(
        "package com.histmersion.kernel.boundary.json\n\n" +
          "object Faults:\n  def text(e: Exception): Option[String] = Option(e.getMessage)\n"
      )
    )

  test("E-SCHEMA: a Schema built by hand; a second JsoniterConfig"):
    val tapir = Placement("library", "infra", List("com.histmersion.api.library", "sttp.tapir", "hearth.kindlings"))
    val schema = "src/main/scala/Schema.scala" ->
      "package sttp.tapir\n\nfinal class Schema[T](val size: Int)\n"
    val config = "src/main/scala/JsoniterConfig.scala" ->
      "package hearth.kindlings.jsoniterderivation\n\nfinal class JsoniterConfig\n"
    val wireHeader = "package com.histmersion.api.library.sources\n\n"
    refuses(
      Rule.Schema,
      tapir,
      Map(
        schema,
        "src/main/scala/A.scala" -> (wireHeader + "import sttp.tapir.Schema\n\nfinal class A:\n" +
          "  def title: Schema[Int] = new Schema[Int](1)\n")
      )
    )
    refuses(
      Rule.Schema,
      tapir,
      Map(
        config,
        "src/main/scala/A.scala" -> (wireHeader + "import hearth.kindlings.jsoniterderivation.JsoniterConfig\n\n" +
          "final class A:\n  given JsoniterConfig = JsoniterConfig()\n")
      )
    )
    admits(tapir, Map(schema, "src/main/scala/A.scala" -> (wireHeader + "final class A\n")))
    val configuration = Map(
      config,
      "src/main/scala/A.scala" -> ("package com.histmersion.kernel.boundary.json\n\n" +
        "import hearth.kindlings.jsoniterderivation.JsoniterConfig\n\n" +
        "object A:\n  given JsoniterConfig = JsoniterConfig()\n")
    )
    val configRoots = List("com.histmersion.kernel.boundary.json", "hearth.kindlings.jsoniterderivation")
    admits(Placement("boundary-json", "boundary", configRoots), configuration)
    refuses(
      Rule.Schema,
      Placement("wire-kernel", "kernel", configRoots),
      configuration
    )

  test("E-NULL: .nn and null literals outside the boundaries and the util infra parts"):
    refuses(Rule.Null, infra, file(header + "object A:\n  def text(s: String | Null): String = s.nn\n"))
    refuses(Rule.Null, infra, file(header + "object A:\n  def empty: String | Null = null\n"))
    admits(
      Placement("util.storage", "infra", List("com.histmersion.util.storage")),
      file("package com.histmersion.util.storage.files\n\nobject A:\n  def text(s: String | Null): String = s.nn\n")
    )

  test("E-DOC: an excuse, a restated signature, a @param that repeats its name"):
    val api = Placement("plugin-api", "plugin-api", List("com.histmersion.plugin.api"))
    val apiHeader = "package com.histmersion.plugin.api.x\n\n"
    refuses(Rule.Doc, api, file(apiHeader + "/** A workaround for the host. */\nfinal class A\n"))
    refuses(Rule.Doc, api, file(apiHeader + "/** The plugin context. */\nfinal class PluginContext\n"))
    refuses(
      Rule.Doc,
      api,
      file(
        apiHeader + "/** Opened once, at start, on the host's thread.\n  * @param limit\n  */\nfinal class A(limit: Int)\n"
      )
    )
    admits(api, file(apiHeader + "/** Opened once, at start, on the host's thread. */\nfinal class A\n"))
