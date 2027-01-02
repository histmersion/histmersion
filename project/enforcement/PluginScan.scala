package histmersion.enforcement

import java.io.{ByteArrayInputStream, DataInputStream, File}
import java.nio.file.{Files, Path}
import sbt.*
import sbt.Keys.*
import scala.jdk.CollectionConverters.*

object PluginScan {
  val ruleId: String = "E-PLUGINSCAN"

  val firstPartyEntrypoints: Map[String, Set[String]] = Map(
    "plugins-media" -> Set(
      "com.histmersion.plugins.media.WikidataMediaPlugin",
      "com.histmersion.plugins.media.DepictsPlugin",
      "com.histmersion.plugins.media.MetPlugin",
      "com.histmersion.plugins.media.ClevelandPlugin",
      "com.histmersion.plugins.media.AicPlugin",
      "com.histmersion.plugins.media.LocPlugin",
      "com.histmersion.plugins.media.PleiadesPlugin",
      "com.histmersion.plugins.media.OpenContextPlugin",
      "com.histmersion.plugins.media.SmithsonianPlugin",
      "com.histmersion.plugins.media.EuropeanaPlugin"
    ),
    "plugins-gazetteers" -> Set(
      "com.histmersion.plugins.gazetteers.ClassicalWorld",
      "com.histmersion.plugins.gazetteers.NamedPeriods",
      "com.histmersion.plugins.gazetteers.PolityPolygons"
    ),
    "plugins-events" -> Set(
      "com.histmersion.plugins.events.GvpPlugin",
      "com.histmersion.plugins.events.NoaaPlugin",
      "com.histmersion.plugins.events.WikidataPlugin"
    ),
    "plugins-ai-http" -> Set(
      "com.histmersion.plugins.aihttp.AnthropicPlugin",
      "com.histmersion.plugins.aihttp.OpenAiPlugin",
      "com.histmersion.plugins.aihttp.LocalPlugin"
    ),
    "plugins-translators" -> Set(
      "com.histmersion.plugins.translators.LibreTranslatePlugin",
      "com.histmersion.plugins.translators.AiTranslatePlugin"
    ),
    "plugins-ai-cli" -> Set(
      "com.histmersion.plugins.aicli.ClaudeCodePlugin",
      "com.histmersion.plugins.aicli.CodexPlugin",
      "com.histmersion.plugins.aicli.OpencodePlugin"
    )
  )

  def entrypointFindings(part: String, resources: File): Seq[String] =
    firstPartyEntrypoints.get(part).toSeq.flatMap { expected =>
      val service = resources / "META-INF" / "services" / "com.histmersion.plugin.api.Plugin"
      val actual =
        if service.isFile then IO.readLines(service).map(_.trim).filter(_.nonEmpty).toSet else Set.empty[String]
      actual.diff(expected).toSeq.map(name => s"the plugin entrypoint $name has not been approved").sorted
    }

  final case class Named(owner: String, member: Option[String])

  private val bannedClasses: Seq[(String, String)] = Seq(
    "java/io/File" -> "files",
    "java/io/RandomAccessFile" -> "files",
    "java/nio/file/" -> "files",
    "java/nio/channels/" -> "files and sockets",
    "java/net/Socket" -> "sockets",
    "java/net/ServerSocket" -> "sockets",
    "java/net/DatagramSocket" -> "sockets",
    "java/net/URLConnection" -> "an HTTP client",
    "java/net/HttpURLConnection" -> "an HTTP client",
    "java/net/URLClassLoader" -> "a class loader",
    "java/net/http/" -> "an HTTP client",
    "java/lang/ProcessBuilder" -> "processes",
    "java/lang/Process" -> "processes",
    "java/lang/reflect/" -> "reflection",
    "java/lang/ClassLoader" -> "a class loader",
    "java/lang/Thread" -> "threads",
    "java/util/concurrent/Executor" -> "threads",
    "java/util/concurrent/ThreadPoolExecutor" -> "threads",
    "java/util/concurrent/ForkJoinPool" -> "threads",
    "sun/misc/Unsafe" -> "Unsafe",
    "jdk/internal/" -> "the JDK's internals",
    "java/sql/" -> "a database",
    "scala/sys/process/" -> "processes"
  )

  private val allowedClasses: Set[String] = Set("java/lang/ThreadLocal", "java/lang/Thread$UncaughtExceptionHandler")

  private val bannedMembers: Seq[(String, Seq[String], String)] = Seq(
    (
      "java/lang/System",
      Seq("getenv", "getProperty", "getProperties", "setProperty", "exit", "load", "loadLibrary"),
      "the environment"
    ),
    (
      "java/lang/Class",
      Seq(
        "forName",
        "getMethod",
        "getMethods",
        "getDeclaredMethod",
        "getDeclaredMethods",
        "getField",
        "getFields",
        "getDeclaredField",
        "getDeclaredFields",
        "getConstructor",
        "getConstructors",
        "getDeclaredConstructor",
        "getDeclaredConstructors",
        "newInstance",
        "getClassLoader"
      ),
      "reflection"
    ),
    ("java/net/URL", Seq("openConnection", "openStream"), "an HTTP client"),
    ("java/lang/Runtime", Seq("exec", "exit", "halt", "load", "loadLibrary", "addShutdownHook"), "processes"),
    (
      "java/lang/invoke/MethodHandles$Lookup",
      Seq(
        "findVirtual",
        "findStatic",
        "findConstructor",
        "findSpecial",
        "findGetter",
        "findSetter",
        "findStaticGetter",
        "findStaticSetter",
        "findClass",
        "unreflect",
        "unreflectConstructor",
        "unreflectGetter",
        "unreflectSetter",
        "defineClass"
      ),
      "reflection"
    )
  )

  def refusal(named: Named): Option[String] = named.member match {
    case None =>
      if allowedClasses.contains(named.owner) then None
      else if named.owner.startsWith("sttp/client4/") && named.owner.contains("Backend") then Some("an HTTP client")
      else bannedClasses.collectFirst { case (prefix, reach) if named.owner.startsWith(prefix) => reach }
    case Some(member) =>
      bannedMembers.collectFirst {
        case (owner, members, reach) if owner == named.owner && members.contains(member) => reach
      }
  }

  def names(bytes: Array[Byte]): Seq[Named] = {
    val in = new DataInputStream(new ByteArrayInputStream(bytes))
    if in.readInt() != 0xcafebabe then Seq.empty
    else {
      in.readUnsignedShort()
      in.readUnsignedShort()
      val count = in.readUnsignedShort()
      val utf8 = scala.collection.mutable.Map.empty[Int, String]
      val classNames = scala.collection.mutable.Map.empty[Int, Int]
      val nameAndTypes = scala.collection.mutable.Map.empty[Int, Int]
      val refs = scala.collection.mutable.ListBuffer.empty[(Int, Int)]
      var index = 1
      while index < count do {
        in.readUnsignedByte() match {
          case 1                => utf8(index) = in.readUTF()
          case 3 | 4            => in.readInt()
          case 5 | 6            => in.readLong(); index += 1
          case 7                => classNames(index) = in.readUnsignedShort()
          case 8 | 16 | 19 | 20 => in.readUnsignedShort()
          case 9 | 10 | 11      => refs += (in.readUnsignedShort() -> in.readUnsignedShort())
          case 12               => nameAndTypes(index) = in.readUnsignedShort(); in.readUnsignedShort()
          case 15               => in.readUnsignedByte(); in.readUnsignedShort()
          case 17 | 18          => in.readUnsignedShort(); in.readUnsignedShort()
          case other            => throw new IllegalStateException(s"constant pool tag $other is not known")
        }
        index += 1
      }
      val classes = classNames.values.flatMap(utf8.get).map(owner => Named(element(owner), None)).toSeq
      val members = refs.toList.flatMap { case (classIndex, nameAndType) =>
        for {
          owner <- classNames.get(classIndex).flatMap(utf8.get)
          name <- nameAndTypes.get(nameAndType).flatMap(utf8.get)
        } yield Named(element(owner), Some(name))
      }
      (classes ++ members).distinct
    }
  }

  private def element(owner: String): String = owner.dropWhile(_ == '[').stripPrefix("L").stripSuffix(";")

  def findings(directories: Seq[File]): Seq[String] =
    directories
      .filter(_.isDirectory)
      .flatMap { directory =>
        val root = directory.toPath
        classFiles(root).flatMap { path =>
          names(Files.readAllBytes(path)).flatMap { named =>
            refusal(named).map { reach =>
              val what = named.member.fold(named.owner)(member => s"${named.owner}.$member")
              s"${root.relativize(path).toString.replace(File.separatorChar, '/')} names $what ($reach)"
            }
          }
        }
      }
      .distinct
      .sorted

  private def classFiles(root: Path): Seq[Path] = {
    val walked = Files.walk(root)
    try walked.iterator().asScala.filter(_.toString.endsWith(".class")).toVector
    finally walked.close()
  }

  val scanned: Seq[PartKind] = Seq(PartKind.Plugin, PartKind.Upstream, PartKind.PluginFixture)

  val settings: Seq[Setting[?]] = Seq(
    Compile / compile := Def.uncached {
      val analysis = (Compile / compile).value
      val inputs = (Compile / classDirectory).value +: Canary.pluginScanFixture(thisProject.value.id).toSeq
      val found = findings(inputs) ++ entrypointFindings(thisProject.value.id, (Compile / resourceDirectory).value)
      if found.nonEmpty then
        throw new MessageOnlyException(
          found
            .map(finding =>
              s"[$ruleId] ${thisProject.value.id}: $finding: a plugin reaches the world only through its Context " +
                "(rewrite/design/plugins.md §2)"
            )
            .mkString("\n")
        )
      analysis
    }
  )
}
