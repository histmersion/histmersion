package com.histmersion
package enforcement.rules

final case class Ban(
    rule: Rule,
    names: List[String],
    prefixes: List[String],
    reason: String,
    allowedIn: Placement => Boolean,
    entryPointsExempt: Boolean
):
  def matches(name: String): Boolean =
    names.contains(name) || prefixes.exists(prefix => name.startsWith(prefix))

object Ban:
  private val nowhere: Placement => Boolean = _ => false

  private def tool(placement: Placement): Boolean = placement.isPart("tool")

  val all: List[Ban] = List(
    Ban(
      Rule.Global,
      List(
        "java.lang.System.getenv",
        "java.lang.System.getProperty",
        "java.lang.System.getProperties",
        "java.lang.System.setProperty",
        "java.lang.System.currentTimeMillis",
        "scala.sys.env",
        "scala.sys.props",
        "java.time.Clock.systemUTC",
        "java.time.Clock.systemDefaultZone",
        "java.time.ZoneId.systemDefault",
        "java.util.Locale.getDefault",
        "java.util.TimeZone.getDefault",
        "java.util.UUID.randomUUID",
        "scala.collection.StringOps.format"
      ),
      Nil,
      "reads the environment, the clock, the default locale or a random source: take it from the composition",
      nowhere,
      entryPointsExempt = true
    ),
    Ban(
      Rule.Out,
      List(
        "scala.Predef.println",
        "scala.Predef.print",
        "scala.Predef.printf",
        "java.lang.System.out",
        "java.lang.System.err",
        "java.lang.System.in"
      ),
      List("scala.Console."),
      "writes to a process stream: user output goes through Console, diagnostics through the log",
      placement => placement.inArea("console"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Reflect,
      List(
        "java.lang.Class.forName",
        "java.lang.Class.getMethod",
        "java.lang.Class.getMethods",
        "java.lang.Class.getDeclaredMethod",
        "java.lang.Class.getDeclaredMethods",
        "java.lang.Class.getField",
        "java.lang.Class.getFields",
        "java.lang.Class.getDeclaredField",
        "java.lang.Class.getDeclaredFields",
        "java.lang.Class.getConstructor",
        "java.lang.Class.getConstructors",
        "java.lang.Class.getDeclaredConstructor",
        "java.lang.Class.getDeclaredConstructors",
        "java.lang.Class.newInstance"
      ),
      List("java.lang.reflect.", "scala.reflect.runtime.", "java.lang.invoke."),
      "is reflection, which the native image cannot see",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.Sleep,
      List("java.lang.Thread.sleep", "ox.sleep"),
      Nil,
      "sleeps: wait on a condition or a clock the test controls",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.Thread,
      List(
        "java.lang.Thread",
        "java.util.concurrent.Executors",
        "java.util.concurrent.ExecutorService",
        "java.util.concurrent.ForkJoinPool",
        "java.util.concurrent.ThreadPoolExecutor",
        "java.util.concurrent.CompletableFuture",
        "scala.concurrent.Future",
        "scala.concurrent.ExecutionContext",
        "scala.concurrent.Await"
      ),
      List("ox.", "java.lang.Thread."),
      "starts or names a thread: concurrency lives in util.runtime",
      placement => placement.inArea("util.runtime"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Carrier,
      List("java.lang.ScopedValue", "java.lang.InheritableThreadLocal"),
      List("java.lang.ScopedValue.", "java.lang.InheritableThreadLocal."),
      "carries a binding into other threads: a shared transaction is carried by util.database.Ambient's ThreadLocal, which no fork inherits (ADR 0073)",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.FileSystem,
      List(
        "java.io.File",
        "java.io.FileInputStream",
        "java.io.FileOutputStream",
        "java.io.FileReader",
        "java.io.FileWriter",
        "java.io.RandomAccessFile",
        "java.nio.channels.FileChannel",
        "scala.io.Source.fromFile"
      ),
      List("java.nio.file.", "java.io.File."),
      "touches the file system: files are reached through util.storage",
      placement => placement.inArea("util.storage") || tool(placement),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Process,
      List("java.lang.ProcessBuilder", "java.lang.Process", "java.lang.Runtime.exec"),
      List("scala.sys.process.", "java.lang.ProcessBuilder.", "java.lang.Process."),
      "launches a process: processes are launched through util.process",
      placement => placement.inArea("util.process") || tool(placement),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Network,
      List(
        "java.net.Socket",
        "java.net.ServerSocket",
        "java.net.DatagramSocket",
        "java.net.HttpURLConnection",
        "java.net.URLConnection",
        "java.net.URL.openConnection",
        "java.net.URL.openStream"
      ),
      List("java.net.http.", "java.net.Socket.", "java.net.ServerSocket."),
      "opens a network connection: HTTP goes through util.http",
      placement => placement.inArea("util.http"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Circe,
      Nil,
      List("io.circe."),
      "names circe: circe lives only in the Chimp and sttp-ai adapters",
      placement => placement.inArea("operations") || placement.inArea("automation") && placement.isPart("infra"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Suppress,
      List("scala.language.unsafeNulls"),
      List("scala.caps.unsafe.", "caps.unsafe."),
      "escapes a compiler check: fix the code instead",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.Derive,
      List(
        "sttp.tapir.Schema.derived",
        "com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker.make",
        "org.virtuslab.yaml.YamlCodec.derived"
      ),
      List("sttp.tapir.generic.auto."),
      "is an upstream derivation: request the Kindlings one in a derives clause (KindlingsSchema, JsonCodec)",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.RawRequest,
      List("org.scalajs.dom.fetch", "org.scalajs.dom.XMLHttpRequest", "org.scalajs.dom.WebSocket"),
      List("org.scalajs.dom.ext.Ajax", "org.scalajs.dom.XMLHttpRequest.", "org.scalajs.dom.experimental.Fetch"),
      "sends a request by hand: every call goes through web-kernel's Request",
      placement => placement.inArea("web-kernel"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.Style,
      List("com.raquo.laminar.keys.StyleProp"),
      List("com.raquo.laminar.defs.styles.", "com.raquo.laminar.api.Laminar.style"),
      "styles an element from code: a state is a class, a value from data a CSS custom property",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.Markup,
      List(
        "org.scalajs.dom.Element.innerHTML",
        "org.scalajs.dom.Element.innerHTML_=",
        "org.scalajs.dom.Element.outerHTML",
        "org.scalajs.dom.Element.outerHTML_=",
        "org.scalajs.dom.Element.insertAdjacentHTML",
        "org.scalajs.dom.Document.write",
        "com.raquo.laminar.defs.props.HtmlProps.htmlProp",
        "com.raquo.laminar.defs.attrs.HtmlAttrs.htmlAttr"
      ),
      List("com.raquo.laminar.api.Laminar.foreign"),
      "puts markup into the page: markup is an Html value, and it reaches the DOM through web-kernel's sink",
      placement => placement.inArea("web-kernel"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.ClassText,
      List(
        "com.raquo.laminar.defs.complex.ComplexHtmlKeys.cls",
        "com.raquo.laminar.defs.complex.ComplexHtmlKeys.className",
        "com.raquo.laminar.defs.complex.ComplexSvgKeys.cls",
        "com.raquo.laminar.defs.complex.ComplexSvgKeys.className",
        "com.raquo.laminar.api.L.cls",
        "com.raquo.laminar.api.L.className",
        "com.raquo.laminar.api.Laminar.cls",
        "com.raquo.laminar.api.Laminar.className"
      ),
      Nil,
      "writes the class attribute from text: name the classes of style.css through web-kernel's Classes",
      placement => placement.inArea("web-kernel"),
      entryPointsExempt = false
    ),
    Ban(
      Rule.ClassText,
      for
        generated <- List("com.histmersion.web.kernel.style", "com.histmersion.api.kernel.style")
        vocabulary <- List("Class", "Token")
        method <- List("fromOrdinal", "valueOf")
      yield s"$generated.$vocabulary.$method",
      Nil,
      "reaches a name of style.css from a number or text: name the case itself",
      nowhere,
      entryPointsExempt = false
    ),
    Ban(
      Rule.Assume,
      List(
        "io.github.iltotore.iron.assume",
        "io.github.iltotore.iron.assumeAll",
        "io.github.iltotore.iron.refineUnsafe",
        "io.github.iltotore.iron.refineAllUnsafe"
      ),
      Nil,
      "builds a refined value without the check: parse it through the companion",
      placement => placement.roots.exists(_.startsWith("com.histmersion.kernel")),
      entryPointsExempt = false
    )
  )
