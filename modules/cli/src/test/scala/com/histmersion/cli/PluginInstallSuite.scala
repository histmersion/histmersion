package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import cli.PluginInstall.{Answer, Command, Coordinates, Described, Entry, Failure, Origin}
  import util.console.Console
  import util.process.{Service, Streamed}
  import util.storage.{Content, Files, Key, Location, Root}

  import munit.FunSuite

  import java.util.concurrent.atomic.AtomicReference

  final class PluginInstallSuite extends FunSuite:
    final private class Recorded extends Console:
      val said: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
      def line(text: String): Unit =
        val _ = said.updateAndGet(_ :+ text)
      def problem(text: String): Unit =
        val _ = said.updateAndGet(_ :+ s"! $text")

    final private class Scripted(
        described: Vector[String],
        exits: Map[String, Int] = Map.empty,
        signed: Boolean = false,
        published: Vector[(String, String)] = Vector.empty
    ) extends PluginInstall.Tools:
      val calls: AtomicReference[Vector[Vector[String]]] = AtomicReference(Vector.empty)
      def relink(arguments: Vector[String], echo: Boolean): Either[String, Answer] =
        val _ = calls.updateAndGet(_ :+ arguments)
        val exit = arguments.headOption.flatMap(exits.get).getOrElse(0)
        arguments.headOption match
          case Some("--describe") =>
            Right(Answer(exit, described, if exit == 0 then "" else "error: refused by the kit"))
          case _ => Right(Answer(exit, Vector("ran"), if exit == 0 then "" else "error: it failed"))
      def signPlugins(): Either[String, Answer] =
        val _ = calls.updateAndGet(_ :+ Vector("sign-plugins"))
        Right(Answer(0, Vector.empty, ""))
      def download(url: String, target: Root): Either[String, Unit] =
        published
          .collectFirst { case (suffix, body) if url.endsWith(suffix) => body }
          .toRight(s"$url: not found (HTTP error)")
          .flatMap(body =>
            for
              folder <- Files.existing(Location.Scratch, target.parent).left.map(_ => s"$url: curl exited 23")
              name <- target.fileName.toRight(s"$url: no file name")
              _ <- folder.write(name, Content.utf8(body)).left.map(_.toString)
            yield ()
          )
      def signing: Boolean = signed
      def repositories: Vector[String] = Vector.empty

    private def hello(state: String = "registered", id: String = "hello", version: String = "0.1.0"): Vector[String] =
      Vector(
        "dependency\torg.example-xml_3-2.4.0.jar",
        s"plugin\t$id\t$version\t24\t$state\t${if state == "registered" then "" else "OtherSpi(hello,23,24)"}",
        s"grant\t$id\thosts\texample.org,www.example.org",
        s"grant\t$id\tregistries\tsource-fetchers",
        s"provides\t$id\tsource-fetcher\t$id",
        "bundled\t30",
        "spi\t24"
      )

    private def withJar[A](use: Root => A): A =
      Files
        .temporary(Location.Scratch) {
          val folder = summon[Files]
          folder
            .write(Key("hello-0.1.0.jar"), Content.utf8("jar bytes"))
            .fold(problems => fail(problems.toString), identity)
          folder
            .write(Key("hello-0.1.0.pom"), Content.utf8("<project/>"))
            .fold(problems => fail(problems.toString), identity)
          use(folder.path(Key("hello-0.1.0.jar")))
        }
        .fold(problems => fail(problems.toString), identity)

    private def text(files: Files, key: Key): String = files.read(key).fold(_ => "<absent>", _.text)

    private def entry(file: String, ids: Vector[String]): Entry =
      Entry(file = file, sha256 = "s", ids = ids, source = "/x")

    test("the command line maps onto the local plugin commands, and nothing else is accepted"):
      assertEquals(
        Command.of(Vector("plugin", "add", "x.jar", "--yes", "--repo", "/m2", "--rebuild")),
        Right(Command.Add("x.jar", yes = true, rebuild = true, Vector("/m2")))
      )
      assertEquals(
        Command.of(Vector("plugin", "add", "-y", "a:b:1")),
        Right(Command.Add("a:b:1", yes = true, rebuild = false, Vector()))
      )
      assertEquals(
        Command.of(Vector("plugin", "rm", "hello", "--rebuild")),
        Right(Command.Remove("hello", rebuild = true))
      )
      assertEquals(Command.of(Vector("plugin", "list")), Right(Command.Listing))
      assertEquals(Command.of(Vector("plugin", "status")), Right(Command.Status))
      assertEquals(
        Command.of(Vector("plugin", "rebuild", "--jvm", "--no-restart")),
        Right(Command.Rebuild(Vector("--jvm", "--no-restart")))
      )
      assertEquals(
        Command.of(Vector("plugin", "rollback", "--no-restart")),
        Right(Command.Rollback(Vector("--no-restart")))
      )
      Vector(
        Vector("plugin", "add"),
        Vector("plugin", "add", "a.jar", "b.jar"),
        Vector("plugin", "add", "a.jar", "--force"),
        Vector("plugin", "rm"),
        Vector("plugin", "rebuild", "--jvm", "--jvm"),
        Vector("plugin", "rebuild", "--everything"),
        Vector("plugin", "rollback", "--jvm"),
        Vector("plugin", "status", "now")
      ).foreach(arguments => assert(Command.of(arguments).isLeft, arguments.toString))
      Vector("add", "rm", "list", "status", "rebuild", "rollback").foreach(word =>
        assert(PluginInstall.selected(Vector("plugin", word)))
      )
      Vector("new", "repo", "kinds").foreach(word => assert(!PluginInstall.selected(Vector("plugin", word))))

    test("a source is a local path, an https URL or Maven coordinates; Scala 3 coordinates gain _3"):
      assertEquals(Origin.of("/tmp/hello-0.1.0.jar"), Right(Origin.Local("/tmp/hello-0.1.0.jar")))
      assertEquals(Origin.of("hello-0.1.0.jar"), Right(Origin.Local("hello-0.1.0.jar")))
      assertEquals(Origin.of("https://example.org/p.jar"), Right(Origin.Url("https://example.org/p.jar")))
      assert(Origin.of("http://example.org/p.jar").isLeft)
      assertEquals(
        Origin.of("com.example:hello:0.1.0"),
        Right(Origin.Maven(Coordinates(group = "com.example", artifact = "hello", version = "0.1.0")))
      )
      assertEquals(
        Origin.of("com.histmersion::histmersion-plugin-oabooks:0.3.0"),
        Right(
          Origin.Maven(
            Coordinates(group = "com.histmersion", artifact = "histmersion-plugin-oabooks_3", version = "0.3.0")
          )
        )
      )
      assert(Origin.of("com.example::hello").isLeft)
      val maven = Coordinates(group = "com.example", artifact = "hello_3", version = "0.1.0")
      assertEquals(maven.spelled, "com.example:hello_3:0.1.0")
      assertEquals(
        maven.url(repository = "https://repo1.maven.org/maven2/", extension = "jar"),
        Right("https://repo1.maven.org/maven2/com/example/hello_3/0.1.0/hello_3-0.1.0.jar")
      )
      assertEquals(
        maven.url(repository = "/nowhere/.m2/repository", extension = "pom"),
        Right("file:///nowhere/.m2/repository/com/example/hello_3/0.1.0/hello_3-0.1.0.pom")
      )

    test("the index round-trips, flattens separators and names what a new jar replaces"):
      val entries = Vector(
        Entry(file = "b-1.jar", sha256 = "bb", ids = Vector("b"), source = "/x/b-1.jar"),
        Entry(file = "a-1.jar", sha256 = "aa", ids = Vector("a", "a2"), source = "/x/a\t1.jar")
      )
      val parsed = Entry.parsed(Entry.text(entries))
      assertEquals(parsed.map(_.file), Vector("a-1.jar", "b-1.jar"))
      assertEquals(parsed.head.ids, Vector("a", "a2"))
      assertEquals(parsed.head.source, "/x/a 1.jar")
      assertEquals(Entry.text(Vector.empty), "")
      assertEquals(Entry.replaced(parsed, ids = Vector("a2"), file = "a-2.jar").map(_.file), Vector("a-1.jar"))
      assertEquals(Entry.replaced(parsed, ids = Vector("c"), file = "b-1.jar").map(_.file), Vector("b-1.jar"))
      assertEquals(Entry.put(parsed, entry("a-1.jar", Vector("a"))).count(_.file == "a-1.jar"), 1)
      assertEquals(Entry.safe("my plugin;1.jar"), "my_plugin_1.jar")

    test("a description reads the server's inventory and refuses what the host would refuse"):
      val described = Described.of(hello())
      assertEquals(described.ids, Vector("hello"))
      assertEquals(described.dependencies, Vector("org.example-xml_3-2.4.0.jar"))
      assertEquals(described.spi, Some("24"))
      assertEquals(
        described.plugins.head.grants,
        Vector("hosts" -> "example.org,www.example.org", "registries" -> "source-fetchers")
      )
      assertEquals(described.plugins.head.provides, Vector("source-fetcher" -> "hello"))
      assertEquals(Described.refusals(described), Vector.empty)
      assertEquals(
        Described.refusals(Described.of(hello(state = "refused"))),
        Vector("hello 0.1.0: OtherSpi(hello,23,24)")
      )
      assertEquals(Described.refusals(Described.of(Vector("bundled\t30"))).size, 1)
      val shown = Described.lines(
        described,
        file = "hello-0.1.0.jar",
        sha256 = "abc",
        source = "/x/hello-0.1.0.jar",
        replaced = Vector("hello-0.0.9.jar")
      )
      assert(shown.contains("plugin hello 0.1.0 · SPI 24 · registered"))
      assert(shown.contains("  asks for hosts: example.org, www.example.org"))
      assert(shown.contains("replaces hello-0.0.9.jar"))
      assert(shown.contains("dependency org.example-xml_3-2.4.0.jar"))
      assertEquals(described.plugins.head.awaiting, None)

    test("a description names the grants awaiting approval with the host's digest and the command"):
      val waiting = Described.of(hello(state = "failed") :+ "approval\thello\tabc123")
      assertEquals(waiting.plugins.head.awaiting, Some("abc123"))
      assertEquals(Described.refusals(waiting), Vector.empty)
      val shown = Described.lines(waiting, file = "h.jar", sha256 = "s", source = "/x/h.jar", replaced = Vector.empty)
      assert(shown.contains("  these grants (sha256:abc123) need your approval: histmersion plugin approve hello"))
      assert(!shown.exists(_.contains("does not register yet")))

    test("the data directory follows the setting, then the platform"):
      assertEquals(PluginInstall.dataDirectory(configured = " /d ", home = "/h", mac = true, None), "/d")
      assertEquals(
        PluginInstall.dataDirectory(configured = "", home = "/h", mac = true, None),
        "/h/Library/Application Support/Histmersion"
      )
      assertEquals(
        PluginInstall.dataDirectory(configured = "", home = "/h", mac = false, Some("/x")),
        "/x/histmersion"
      )
      assertEquals(
        PluginInstall.dataDirectory(configured = "", home = "/h", mac = false, Some("")),
        "/h/.local/share/histmersion"
      )

    test("add stages the jar with its POM, describes it, installs it, records it and resolves the set"):
      val plugins = Files.inMemory(Location.Plugins)
      val tools = Scripted(hello(), signed = true)
      val console = Recorded()
      val answer = withJar(jar =>
        PluginInstall(plugins, tools)(using console).run(
          Command.Add(jar.spelled, yes = true, rebuild = false, Vector())
        )
      )
      assert(answer.isRight, answer.toString)
      assertEquals(text(plugins, Key("hello-0.1.0.jar")), "jar bytes")
      assertEquals(text(plugins, Key("hello-0.1.0.pom")), "<project/>")
      val index = Entry.parsed(text(plugins, Key("index.tsv")))
      assertEquals(index.map(e => e.file -> e.ids), Vector("hello-0.1.0.jar" -> Vector("hello")))
      assertEquals(index.head.sha256, PluginInstall.sha256(Content.utf8("jar bytes")))
      assertEquals(plugins.list(Key(".staging")).getOrElse(Vector.empty), Vector.empty)
      val calls = tools.calls.get()
      assertEquals(calls.map(_.head), Vector("--describe", "--resolve", "sign-plugins"))
      assert(console.said.get().contains("plugin hello 0.1.0 · SPI 24 · registered"))

    test("add fetches Maven coordinates into a fresh install's plugins folder, which has no staging folder yet"):
      val jar = "jar bytes"
      val pom = "<project/>"
      val published = Vector(
        ".jar.sha256" -> PluginInstall.sha256(Content.utf8(jar)),
        ".pom.sha256" -> PluginInstall.sha256(Content.utf8(pom)),
        ".jar" -> jar,
        ".pom" -> pom
      )
      Files
        .temporary(Location.Plugins) {
          val plugins = summon[Files]
          val answer = PluginInstall(plugins, Scripted(hello(), published = published))(using Recorded()).run(
            Command.Add("org.example::hello:0.1.0", yes = true, rebuild = false, Vector("https://repo.example.org/m2"))
          )
          assert(answer.isRight, answer.toString)
          assertEquals(text(plugins, Key("hello_3-0.1.0.jar")), jar)
          assertEquals(text(plugins, Key("hello_3-0.1.0.pom")), pom)
        }
        .fold(problems => fail(problems.toString), identity)

    test("add refuses a refused plugin and installs nothing"):
      val plugins = Files.inMemory(Location.Plugins)
      val answer = withJar(jar =>
        PluginInstall(plugins, Scripted(hello(state = "refused")))(using Recorded())
          .run(Command.Add(jar.spelled, yes = true, rebuild = false, Vector()))
      )
      assertEquals(answer.left.map(_.exit), Left(2))
      assert(!plugins.exists(Key("hello-0.1.0.jar")))
      assert(!plugins.exists(Key("index.tsv")))

    test("add without --yes and without a terminal installs nothing"):
      val plugins = Files.inMemory(Location.Plugins)
      val answer = withJar(jar =>
        PluginInstall(plugins, Scripted(hello()))(using Recorded())
          .run(Command.Add(jar.spelled, yes = false, rebuild = false, Vector()))
      )
      assert(answer.left.exists(_.sentence.contains("--yes")), answer.toString)
      assert(!plugins.exists(Key("hello-0.1.0.jar")))

    test("a describe failure keeps its exit code"):
      val plugins = Files.inMemory(Location.Plugins)
      val answer = withJar(jar =>
        PluginInstall(plugins, Scripted(hello(), Map("--describe" -> 3)))(using Recorded())
          .run(Command.Add(jar.spelled, yes = true, rebuild = false, Vector()))
      )
      assertEquals(answer, Left(Failure(3, "error: refused by the kit")))

    test("a new version replaces the jar that provided the same plugin"):
      val plugins = Files.inMemory(Location.Plugins)
      val old = entry("hello-0.0.9.jar", Vector("hello"))
      plugins.write(Key("hello-0.0.9.jar"), Content.utf8("old")).fold(p => fail(p.toString), identity)
      plugins.write(Key("hello-0.0.9.pom"), Content.utf8("old pom")).fold(p => fail(p.toString), identity)
      plugins.write(Key("index.tsv"), Content.utf8(Entry.text(Vector(old)))).fold(p => fail(p.toString), identity)
      val answer = withJar(jar =>
        PluginInstall(plugins, Scripted(hello()))(using Recorded())
          .run(Command.Add(jar.spelled, yes = true, rebuild = false, Vector()))
      )
      assert(answer.isRight, answer.toString)
      assert(!plugins.exists(Key("hello-0.0.9.jar")))
      assert(!plugins.exists(Key("hello-0.0.9.pom")))
      assertEquals(Entry.parsed(text(plugins, Key("index.tsv"))).map(_.file), Vector("hello-0.1.0.jar"))

    test("rm removes a plugin by id or file, with its POM and index entry, then resolves; an unknown one is refused"):
      val plugins = Files.inMemory(Location.Plugins)
      val installed = entry("hello-0.1.0.jar", Vector("hello"))
      plugins.write(Key("hello-0.1.0.jar"), Content.utf8("jar")).fold(p => fail(p.toString), identity)
      plugins.write(Key("hello-0.1.0.pom"), Content.utf8("pom")).fold(p => fail(p.toString), identity)
      plugins
        .write(Key("index.tsv"), Content.utf8(Entry.text(Vector(installed))))
        .fold(p => fail(p.toString), identity)
      val tools = Scripted(hello())
      val install = PluginInstall(plugins, tools)(using Recorded())
      assertEquals(install.run(Command.Remove("absent", rebuild = false)).left.map(_.exit), Left(2))
      assertEquals(install.run(Command.Remove("hello", rebuild = true)), Right("removed hello-0.1.0.jar\n"))
      assert(!plugins.exists(Key("hello-0.1.0.jar")))
      assert(!plugins.exists(Key("hello-0.1.0.pom")))
      assertEquals(text(plugins, Key("index.tsv")), "")
      assertEquals(tools.calls.get(), Vector(Vector("--resolve"), Vector()))

    test("list names each jar with its plugins, and a dropped-in jar as undescribed"):
      val plugins = Files.inMemory(Location.Plugins)
      plugins.write(Key("a-1.jar"), Content.utf8("a")).fold(p => fail(p.toString), identity)
      plugins.write(Key("b-1.jar"), Content.utf8("b")).fold(p => fail(p.toString), identity)
      plugins
        .write(Key("index.tsv"), Content.utf8(Entry.text(Vector(entry("a-1.jar", Vector("a"))))))
        .fold(p => fail(p.toString), identity)
      val listed = PluginInstall(plugins, Scripted(hello()))(using Recorded()).run(Command.Listing)
      assertEquals(
        listed,
        Right("a-1.jar  a  from /x\nb-1.jar  (dropped in; not described: histmersion plugin add it)\n")
      )
      assertEquals(
        PluginInstall(Files.inMemory(Location.Plugins), Scripted(hello()))(using Recorded()).run(Command.Listing),
        Right("no plugins installed\n")
      )

    test("rebuild, rollback and status pass their flags to the relink tool and keep its exit code"):
      val tools = Scripted(hello(), Map("--rollback" -> 4))
      val install = PluginInstall(Files.inMemory(Location.Plugins), tools)(using Recorded())
      assertEquals(install.run(Command.Rebuild(Vector("--jvm"))), Right(""))
      assertEquals(install.run(Command.Status), Right(""))
      assertEquals(install.run(Command.Rollback(Vector("--no-restart"))), Left(Failure(4, "error: it failed")))
      assertEquals(tools.calls.get(), Vector(Vector("--jvm"), Vector("--status"), Vector("--rollback", "--no-restart")))

    test("the command limits come from the settings and are refused when out of range"):
      assert(PluginInstall.Live.limits(minutes = 60L, output = 1024, grace = 2000L).isRight)
      assert(PluginInstall.Live.limits(minutes = 0L, output = 1024, grace = 2000L).isLeft)
      assert(PluginInstall.Live.limits(minutes = 60L, output = 0, grace = 2000L).isLeft)
      assert(PluginInstall.Live.limits(minutes = 60L, output = 1024, grace = -1L).isLeft)
      val kept = PluginInstall.Live.kitVariables.size
      assertEquals(PluginInstall.Live.changes(" ").size, kept)
      assertEquals(PluginInstall.Live.changes("/data").size, kept + 1)

    test(
      "the relink keeps the variables that name its service, settings and JDK, so a scratch install never restarts another"
    ):
      val kept = PluginInstall.Live.changes("/data").collect { case Streamed.Change.Keep(name) => name }
      Vector(
        Service.Name("HISTMERSION_SERVICE"),
        Service.Name("HISTMERSION_SERVICE_LABEL"),
        Service.Name("HISTMERSION_CONFIG"),
        Service.Name("HISTMERSION_JAVA_HOME"),
        Service.Name("JAVA_HOME")
      ).foreach(name => assert(kept.contains(name)))
      assertEquals(kept.distinct.size, kept.size)
}
