package com.histmersion
package config.settings

import kernel.boundary.config.NewtypeConfig.given
import util.settings.{Page, Setting}

import munit.FunSuite

final class LayersSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # Where the server listens.
      |    host = ["127.0.0.1"]
      |    host = ${?HISTMERSION_BIND}
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |  config {
      |    # Watch the file.
      |    watch = false
      |    watch = ${?HISTMERSION_WATCH}
      |  }
      |  db {
      |    # The database password.
      |    password = ""
      |    password = ${?HISTMERSION_DB_PASSWORD}
      |  }
      |  ui {
      |    # The page's title.
      |    title = "Histmersion"
      |  }
      |}
      |""".stripMargin

  private def layers(user: Option[String], environment: Map[String, String]): Layers =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), environment)
      .fold(problem => fail(problem.toString), identity)

  private def reading(found: Layers, key: String): Setting.Reading =
    found
      .readings(ReferenceConf.of(reference).catalogue)
      .find(_.setting.key == ReferenceConf.read[Setting.Key](key))
      .getOrElse(fail(s"no $key"))

  private def value(text: String): Option[Setting.Value] = Some(ReferenceConf.read[Setting.Value](text))

  test("a setting set nowhere is its default"):
    val found = reading(layers(None, Map.empty), "histmersion.ui.title")
    assertEquals(
      (found.inFile, found.effective, found.source),
      (None, value("\"Histmersion\""), Setting.Source.Default)
    )

  test("the user file overrides the default and is shown as the file's value"):
    val found = reading(layers(Some("histmersion.ui.title = Mine"), Map.empty), "histmersion.ui.title")
    assertEquals(
      (found.inFile, found.effective, found.source),
      (value("\"Mine\""), value("\"Mine\""), Setting.Source.File)
    )

  test("the environment overrides the user file, which stays shown as written"):
    val found = reading(
      layers(Some("histmersion.server.port = 9000"), Map("HISTMERSION_PORT" -> "9100")),
      "histmersion.server.port"
    )
    assertEquals(
      (found.inFile, found.effective, found.source),
      (value("9000"), value("9100"), Setting.Source.Environment)
    )

  test("an environment variable is read as its setting's kind"):
    val found = layers(None, Map("HISTMERSION_PORT" -> " 9100 ", "HISTMERSION_WATCH" -> "Yes"))
    assertEquals(reading(found, "histmersion.server.port").effective, value("9100"))
    assertEquals(reading(found, "histmersion.config.watch").effective, value("true"))

  test("an environment variable that is not its setting's kind is refused, naming the variable"):
    assertEquals(
      Layers.of(reference, Layers.UserFile.none, Map("HISTMERSION_PORT" -> "eighty")),
      Left(Setting.Problem.Mistyped(ReferenceConf.read[Setting.Variable]("HISTMERSION_PORT"), Setting.Kind.Number))
    )
    assertEquals(
      Layers.of(reference, Layers.UserFile.none, Map("HISTMERSION_WATCH" -> "maybe")).left.map(_.outcome.toString),
      Left("Usage")
    )

  test("a credential shows only its form, never its value"):
    val found = reading(layers(Some("histmersion.db.password = hunter2"), Map.empty), "histmersion.db.password")
    assertEquals(
      (found.inFile, found.effective, found.credential.map(_.form)),
      (None, None, Some(Setting.Form.Plain))
    )
    assertEquals(
      reading(layers(None, Map.empty), "histmersion.db.password").credential.map(_.form),
      Some(Setting.Form.Unset)
    )

  test("a list setting reads its variable as comma-separated items"):
    val found =
      reading(layers(None, Map("HISTMERSION_BIND" -> "127.0.0.1, 100.101.102.103")), "histmersion.server.host")
    assertEquals(found.effective, value("[\"127.0.0.1\",\"100.101.102.103\"]"))

  test("a multiline list retains its documentation and following environment variable"):
    val text = """histmersion {
      |  data {
      |    # Dataset attribution.
      |    credits = [
      |      { name = "One", credit = "A ] bracket" }
      |    ]
      |    credits = ${?HISTMERSION_DATA_CREDITS}
      |  }
      |}
      |""".stripMargin
    val setting = ReferenceConf
      .of(text)
      .catalogue
      .settings
      .find(_.key == key("histmersion.data.credits"))
      .getOrElse(fail("no credits setting"))
    assertEquals(setting.doc, Some(ReferenceConf.read[Setting.Doc]("Dataset attribution.")))
    assertEquals(setting.variable, Some(ReferenceConf.read[Setting.Variable]("HISTMERSION_DATA_CREDITS")))

  test("a list environment variable accepts structured HOCON and refuses a malformed list"):
    val text = """histmersion {
      |  data {
      |    credits = []
      |    credits = ${?HISTMERSION_DATA_CREDITS}
      |  }
      |}
      |""".stripMargin
    val overridden = Layers
      .of(
        text,
        Layers.UserFile.none,
        Map("HISTMERSION_DATA_CREDITS" -> "[{name = Dataset, credit = \"Contributor, team\", on-map = false}]")
      )
      .getOrElse(fail("credits did not parse"))
    val entry = overridden.resolved.getConfigList("histmersion.data.credits").get(0)
    assertEquals(entry.getString("credit"), "Contributor, team")
    assertEquals(entry.getBoolean("on-map"), false)
    assertEquals(
      Layers.of(text, Layers.UserFile.none, Map("HISTMERSION_DATA_CREDITS" -> "[broken")),
      Left(
        Setting.Problem.Mistyped(ReferenceConf.read[Setting.Variable]("HISTMERSION_DATA_CREDITS"), Setting.Kind.Items)
      )
    )

  test("a variable no setting names is not read, and system properties never are"):
    val found = layers(None, Map("HISTMERSION_UNKNOWN" -> "x"))
    assertEquals(found.resolved.hasPath("histmersion.unknown"), false)
    assertEquals(found.resolved.hasPath("java.version"), false)

  test("a setting with no default is declared by its variable alone, and set only by the file or the variable"):
    val text = "histmersion {\n  db {\n    url = ${?HISTMERSION_DB_URL}\n  }\n}\n"
    val setting = ReferenceConf.of(text).catalogue.settings.find(_.key == key("histmersion.db.url"))
    assertEquals(setting.map(_.default), Some(None))
    assertEquals(setting.flatMap(_.variable), Some(ReferenceConf.read[Setting.Variable]("HISTMERSION_DB_URL")))
    def url(user: Option[String], environment: Map[String, String]): Option[String] =
      Layers
        .of(text, Layers.UserFile(path = None, text = user), environment)
        .toOption
        .filter(_.resolved.hasPath("histmersion.db.url"))
        .map(_.resolved.getString("histmersion.db.url"))
    assertEquals(url(None, Map.empty), None)
    assertEquals(url(Some("histmersion.db.url = \"jdbc:a\""), Map.empty), Some("jdbc:a"))
    assertEquals(url(Some("histmersion.db.url = \"jdbc:a\""), Map("HISTMERSION_DB_URL" -> "jdbc:b")), Some("jdbc:b"))

  test("an unreadable user file is refused with the line it fails on"):
    val unreadable = Layers.UserFile(path = None, text = Some("histmersion {\n  ui {\n    title = \n"))
    assertEquals(Layers.of(reference, unreadable, Map.empty).left.map(_.outcome.toString), Left("Usage"))
    val line = Layers.of(reference, unreadable, Map.empty) match
      case Left(Setting.Problem.Unreadable(at)) => at
      case Left(Setting.Problem.Mistyped(_, _)) => fail("a file was refused for a variable")
      case Left(Setting.Problem.Malformed(_))   => fail("a file was refused for a malformed setting")
      case Left(Setting.Problem.Undeclared(_))  => fail("a file was refused for an unknown key")
      case Right(_)                             => fail("an unreadable file was read")
    assert(line.isDefined)

  test("the bundled reference.conf layers without a user file or environment"):
    val bundled = ReferenceConf.bundled(getClass.getClassLoader)
    val text = String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")
    val found = Layers.of(text, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)
    assert(found.readings(bundled.catalogue).forall(_.source == Setting.Source.Default))

  test("the user file is described by where it is shown, whether it exists and the SHA-256 of its text"):
    assertEquals(layers(None, Map.empty).file, Page.File.absent)
    val shown =
      Layers.of(reference, Layers.UserFile(path = Some("/home/a/histmersion.conf"), text = Some("")), Map.empty)
    assertEquals(
      shown.map(_.file),
      Right(
        Page.File(
          Some(ReferenceConf.read[Page.File.Path]("/home/a/histmersion.conf")),
          Page.File.Presence.Exists,
          ReferenceConf.read[Page.File.Version]("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
          Vector.empty
        )
      )
    )

  private def unknown(user: String): Vector[Page.File.Unknown] = layers(Some(user), Map.empty).file.unknown

  private def undeclared(user: String): Either[Setting.Problem, Layers] =
    Layers.of(reference, Layers.UserFile(path = None, text = Some(user)), Map.empty)

  private def key(text: String): Setting.Key = ReferenceConf.read[Setting.Key](text)

  test("a key of the user file that is no setting under the root refuses the file, naming it"):
    undeclared("histmersion.ui.titel = Mine\nhistmersion.ui.title = Mine\nport = 8100") match
      case Left(Setting.Problem.Undeclared(keys)) => assertEquals(keys.toVector, Vector(key("histmersion.ui.titel")))
      case other                                  => fail(other.toString)

  test("a misnamed database block refuses the file: nothing falls back to a default database"):
    undeclared("histmersion.database { url = \"jdbc:postgresql://127.0.0.1:1/x_test\" }") match
      case Left(Setting.Problem.Undeclared(keys)) =>
        assertEquals(keys.toVector, Vector(key("histmersion.database.url")))
      case other => fail(other.toString)

  test("a key outside the root is named and ignored"):
    assertEquals(
      unknown("histmersion.ui.title = Mine\nport = 8100"),
      Vector(Page.File.Unknown.OutsideRoot(key("port")))
    )

  test("a block no setting is under is refused with every leaf"):
    undeclared("histmersion.search { limit = 5, depth = 2 }\nhistmersion.ui {}") match
      case Left(Setting.Problem.Undeclared(keys)) =>
        assertEquals(keys.toVector, Vector(key("histmersion.search.depth"), key("histmersion.search.limit")))
      case other => fail(other.toString)

  test("an open block's keys, a setting's own block and an empty block on the way to settings are no unknown keys"):
    assertEquals(
      unknown("histmersion.plugins.hello { greeting = hi }\nhistmersion.server {}\nhistmersion {}"),
      Vector()
    )

  test("an unknown key reads as a sentence that names it"):
    assertEquals(
      unknown("port = 8100").map(_.sentence),
      Vector(Page.Sentence("port is no setting: it is ignored (settings go under histmersion { … })"))
    )
    val refused = undeclared("histmersion.search { limit = 5, depth = 2 }").left.map(_.sentence)
    assertEquals(
      refused.left.toOption,
      Some(
        Page.Sentence(
          "histmersion.search.depth, histmersion.search.limit are no settings: " +
            "the settings are not read with keys they do not know"
        )
      )
    )
    assertEquals(
      undeclared("histmersion.ui.titel = Mine").left.map(_.sentence).left.toOption,
      Some(Page.Sentence("histmersion.ui.titel is no setting: the settings are not read with a key they do not know"))
    )

  test("the first-run setup is due until it is completed or the user file sets a setting"):
    assertEquals(layers(None, Map.empty).setup, Page.Setup.Due)
    assertEquals(layers(Some("# nothing yet"), Map.empty).setup, Page.Setup.Due)
    assertEquals(layers(Some("histmersion.ui.title = Mine"), Map.empty).setup, Page.Setup.Done)
    val completed = Layers
      .of(s"$reference\nhistmersion.setup.completed = true\n", Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    assertEquals(completed.setup, Page.Setup.Done)

  test("the keys a reread changes are the resolved leaves that differ, a key the file adds or drops among them"):
    val before = layers(Some("histmersion.ui.title = Mine"), Map("HISTMERSION_PORT" -> "9000"))
    val after = before
      .withUserText("histmersion.ui.title = Mine\nhistmersion.server.port = 8100\nhistmersion.config.watch = true")
      .fold(problem => fail(problem.toString), identity)
    assertEquals(before.changed(after), Vector(ReferenceConf.read[Setting.Key]("histmersion.config.watch")))
    val dropped = after.withUserText("").fold(problem => fail(problem.toString), identity)
    assertEquals(
      after.changed(dropped),
      Vector("histmersion.config.watch", "histmersion.ui.title").map(ReferenceConf.read[Setting.Key])
    )
    assertEquals(dropped.changed(dropped), Vector.empty)

  test("a reread takes the file as it is now, or its absence, over the same reference and environment"):
    val before = layers(None, Map("HISTMERSION_PORT" -> "9000"))
    val reread = before
      .reread(Some(ReferenceConf.read[Page.File.Text]("histmersion.ui.title = Mine")), Map.empty)
      .fold(problem => fail(problem.toString), identity)
    assertEquals(reading(reread, "histmersion.ui.title").effective, Some(Setting.Value("\"Mine\"")))
    assertEquals(reading(reread, "histmersion.server.port").effective, Some(Setting.Value("9000")))
    assertEquals(reread.file.presence, Page.File.Presence.Exists)
    val gone = reread.reread(None, Map.empty).fold(problem => fail(problem.toString), identity)
    assertEquals(gone.file.presence, Page.File.Presence.Missing)
    assertEquals(reread.changed(gone), Vector(ReferenceConf.read[Setting.Key]("histmersion.ui.title")))

  test("a setting the file writes with a substitution is locked, shown from the file, its value resolved"):
    val found = layers(Some("histmersion.ui.title = ${?HISTMERSION_TITLE}\nhistmersion.server.port = 8100"), Map.empty)
    val title = reading(found, "histmersion.ui.title")
    assertEquals(
      (title.lock, title.inFile, title.source, title.effective),
      (Some(Setting.Lock.Substituted), None, Setting.Source.File, value("\"Histmersion\""))
    )
    assertEquals(reading(found, "histmersion.server.port").lock, None)

  test("a setting an included file writes is locked as included, its value applied; the file's own are not"):
    val found = Layers
      .of(
        reference,
        Layers.UserFile(
          path = None,
          text = Some("include \"ports.conf\"\nhistmersion.ui.title = Mine"),
          included = Map(Setting.Lock.File("ports.conf") -> "histmersion.server.port = 8100")
        ),
        Map.empty
      )
      .fold(problem => fail(problem.toString), identity)
    val port = reading(found, "histmersion.server.port")
    assertEquals(
      (port.lock, port.inFile, port.source, port.effective),
      (Some(Setting.Lock.Included(Setting.Lock.File("ports.conf"))), None, Setting.Source.File, value("8100"))
    )
    assertEquals(reading(found, "histmersion.ui.title").lock, None)

  test("an include the file names but nobody supplied is empty, as HOCON's missing include"):
    val found = layers(Some("include \"gone.conf\"\nhistmersion.ui.title = Mine"), Map.empty)
    assertEquals(reading(found, "histmersion.ui.title").effective, value("\"Mine\""))
    assertEquals(reading(found, "histmersion.server.port").lock, None)

  test("includes names the files a text includes, each once"):
    val text = "include \"a.conf\"\ninclude \"b.conf\"\ninclude \"a.conf\"\nhistmersion.ui.title = x"
    assertEquals(
      Layers.includes(ReferenceConf.read[Page.File.Text](text)),
      Right(Vector(Setting.Lock.File("a.conf"), Setting.Lock.File("b.conf")))
    )

  test("files that include each other are read once each, without looping"):
    val found = Layers
      .of(
        reference,
        Layers.UserFile(
          path = None,
          text = Some("include \"a.conf\""),
          included = Map(
            Setting.Lock.File("a.conf") -> "include \"b.conf\"\nhistmersion.ui.title = A",
            Setting.Lock.File("b.conf") -> "include \"a.conf\"\nhistmersion.server.port = 8200"
          )
        ),
        Map.empty
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(
      reading(found, "histmersion.server.port").lock,
      Some(Setting.Lock.Included(Setting.Lock.File("b.conf")))
    )
    assertEquals(reading(found, "histmersion.ui.title").effective, value("\"A\""))

  test("keeping running values holds the restart-only keys where they run, set or unset, and takes the rest"):
    val running = Layers
      .of(
        reference + "histmersion.db.url = ${?HISTMERSION_DB_URL}\n",
        Layers.UserFile(path = None, text = Some("histmersion.ui.title = Mine")),
        Map.empty
      )
      .fold(problem => fail(problem.toString), identity)
    val after = running
      .withUserText("histmersion.ui.title = Theirs\nhistmersion.server.port = 8100\nhistmersion.db.url = \"jdbc:x\"")
      .fold(problem => fail(problem.toString), identity)
    val kept = after.keeping(running, Vector("histmersion.server.port", "histmersion.db.url").map(key))
    assertEquals(
      running.changed(kept),
      Vector(ReferenceConf.read[Setting.Key]("histmersion.ui.title"))
    )
    assertEquals(kept.resolved.getInt("histmersion.server.port"), 8000)
    assertEquals(kept.resolved.hasPath("histmersion.db.url"), false)
    assertEquals(kept.file, after.file)

  test(
    "the settings file is HISTMERSION_CONFIG, else XDG_CONFIG_HOME's histmersion/histmersion.conf, else ~/.config's"
  ):
    val home = "/home/reader"
    assertEquals(
      Layers.UserFile.located(Map("HISTMERSION_CONFIG" -> " /etc/work.conf "), home),
      Layers.UserFile.Located(directory = "/etc", name = "work.conf")
    )
    assertEquals(
      Layers.UserFile.located(Map("HISTMERSION_CONFIG" -> "~/notes/h.conf", "XDG_CONFIG_HOME" -> "/x"), home),
      Layers.UserFile.Located(directory = "/home/reader/notes", name = "h.conf")
    )
    assertEquals(
      Layers.UserFile.located(Map("HISTMERSION_CONFIG" -> "  ", "XDG_CONFIG_HOME" -> "/x"), home),
      Layers.UserFile.Located(directory = "/x/histmersion", name = "histmersion.conf")
    )
    assertEquals(
      Layers.UserFile.located(Map("XDG_CONFIG_HOME" -> ""), home).path,
      "/home/reader/.config/histmersion/histmersion.conf"
    )
