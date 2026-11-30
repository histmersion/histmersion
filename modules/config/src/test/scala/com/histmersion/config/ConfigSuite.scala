package com.histmersion
package config

import com.histmersion.util.problem.{Problem, Raised}
import com.histmersion.util.problem.Text.{sentence, sentences}
import com.histmersion.util.nonempty.NonEmptyVector

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import com.histmersion.config.testsupport.ComparedByValue.given
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class ConfigSuite extends munit.FunSuite:
  test("reference.conf loads with defaults"):
    val cfg = AppConfig.load()
    assert(cfg.server.port.value > 0)
    assert(cfg.db.url.value.startsWith("jdbc:postgresql://"))
    assert(cfg.ui.time.min.value < cfg.ui.time.defaultFrom.value)
    assert(cfg.limits.search.value > 0)

  test("the events region and the base-map download default to the whole world"):
    assertEquals(AppConfig.load().events.region, "-180,-90,180,90")
    assertEquals(AppConfig.load().basemap.bbox, "world")
    val langs = AppConfig.load().events.wikidata.languageList
    assert(List("zh", "ja", "ar", "hi", "mul").forall(langs.contains), s"an event outside Europe gets a label: $langs")

  test("env overrides (always strings) are accepted for numeric keys"):
    val env = org.ekrich.config.ConfigFactory
      .parseMap(java.util.Map.of("HISTMERSION_PORT", "8011", "HISTMERSION_SERVER_URL", "http://h:1"))
    val cfg = AppConfig.load(env)
    assertEquals(cfg.server.port, 8011)
    assertEquals(cfg.cli.serverUrl, "http://h:1")

  test("non-numeric env value is a clear error"):
    val env = org.ekrich.config.ConfigFactory.parseMap(java.util.Map.of("HISTMERSION_PORT", "eighty"))
    val e = intercept[RuntimeException](AppConfig.load(env))
    assert(e.getMessage.contains("'eighty' is not a int"), e.getMessage)

  private def env(kv: (String, String)*): org.ekrich.config.Config =
    org.ekrich.config.ConfigFactory.parseMap(kv.toMap.asJava)

  private def confFile(text: String): Path =
    val d = Files.createTempDirectory("histmersion-conf")
    Files.writeString(d.resolve("histmersion.conf"), text)

  private def loaded(e: org.ekrich.config.Config, file: Path): LoadedConfig =
    AppConfig.loadWithUserFile(e, Some(file)).fold(m => fail(m.sentences.mkString("; ")), identity)

  test("user file: the environment beats the file, the file beats reference.conf (a key with an env mapping)"):
    val f = confFile("histmersion { server { port = 8123 }, agents.step.max-tokens = 999 }")
    val fileOnly = loaded(env(), f).config
    assertEquals(fileOnly.server.port, 8123, "the file beats reference.conf")
    assertEquals(fileOnly.agents.step.maxTokens, 999)
    val both = loaded(env("HISTMERSION_PORT" -> "8011", "HISTMERSION_AGENTS_MAX_TOKENS" -> "77"), f).config
    assertEquals(both.server.port, 8011, "the env beats the file even though the file sets the key")
    assertEquals(both.agents.step.maxTokens, 77)
    assertEquals(AppConfig.load().server.port, 8000, "reference.conf alone is unchanged")

  test("user file: a key with no env mapping is taken from the file; other keys keep their env overrides"):
    val f = confFile("""histmersion.converter.health-cache-ms = 1234
                       |histmersion.lint.max-items = 42
                       |""".stripMargin)
    val c = loaded(env("HISTMERSION_DB_URL" -> "jdbc:postgresql://h:1/x"), f).config
    assertEquals(c.converter.healthCacheMs, 1234)
    assertEquals(c.lint.maxItems, 42)
    assertEquals(c.db.url, "jdbc:postgresql://h:1/x", "a key the file does not touch still takes its env var")
    assertEquals(c.server.port, 8000)

  test("user file: substitutions in the file read the environment"):
    val f = confFile("histmersion.corpus.dir = ${?MY_CORPUS}")
    assertEquals(loaded(env("MY_CORPUS" -> "/srv/c"), f).config.corpus.dir, "/srv/c")

  test("corpus.dir is configured only when it names a directory; empty, it is the problem naming the setting"):
    assertEquals(
      AppConfig.load(env("HISTMERSION_CORPUS_DIR" -> " /srv/c ")).corpus.dir.configured.map(d => d.value: String),
      Right("/srv/c")
    )
    List(env(), env("HISTMERSION_CORPUS_DIR" -> "  ")).foreach { e =>
      assertEquals(
        AppConfig.load(e).corpus.dir.configured.left.map(_.sentence),
        Left("histmersion.corpus.dir is empty")
      )
    }

  test("user file: a missing file means the defaults, and says so"):
    val missing = Files.createTempDirectory("histmersion-conf").resolve("histmersion.conf")
    val l = loaded(env(), missing)
    assertEquals(l.config, AppConfig.load(env()))
    assertEquals(l.file, UserConfigFile(Some(missing), loaded = UserConfigFile.Loaded(false)))

  test("user file: one that does not parse stops the load with an error naming the file"):
    val f = confFile("histmersion { server { port = 8123 \n")
    val e = AppConfig.loadWithUserFile(env(), Some(f)).swap.getOrElse(fail("a broken file loaded")).toVector
    e match
      case Vector(Problem.Io.Corrupt(Problem.Io.Format.Hocon, where, Problem.Io.Damage.Unreadable(_))) =>
        assertEquals(where, Problem.Where(s"$f"))
      case other => fail(s"not the file's HOCON: $other")

  test("user file: a value of the wrong type is an error naming the file and the key"):
    val f = confFile("histmersion.server.port = eighty")
    def wrongKind(key: String, expected: Problem.Config.ValueKind): Problem =
      Problem.Config
        .Setting(Problem.SettingKey(s"$key"), Problem.Config.Fault.WrongKind(expected, Problem.Config.ValueKind.Text))
    val port = wrongKind("histmersion.server.port", Problem.Config.ValueKind.Number)
    assertEquals(AppConfig.loadWithUserFile(env(), Some(f)).swap.map(_.toVector), Right(Vector(port)))
    assertEquals(port.sentence, "histmersion.server.port must be a number, not text")
    val shadowed = AppConfig.loadWithUserFile(env("HISTMERSION_PORT" -> "8011"), Some(f))
    assertEquals(
      shadowed.swap.map(_.toVector),
      Right(Vector(port)),
      s"a mistyped setting is an error even while an env var shadows it: $shadowed"
    )
    val nested = confFile("histmersion { agents { scheduler { enabled = sometimes } } }")
    assertEquals(
      AppConfig.loadWithUserFile(env(), Some(nested)).swap.map(_.toVector),
      Right(Vector(wrongKind("histmersion.agents.scheduler.enabled", Problem.Config.ValueKind.Flag)))
    )

  test(
    "user file: the removed agents.scheduler.tick-seconds (phase 3) is ignored, not an error; the watch defaults load"
  ):
    val f = confFile("histmersion { agents { scheduler { tick-seconds = 60, min-interval-minutes = 90 } } }")
    val c = loaded(env(), f).config
    assertEquals(c.agents.scheduler.minIntervalMinutes, 90)
    assertEquals(
      (
        c.libraryAgents.managers.watch.cron,
        c.libraryAgents.managers.watch.autoIngestPerDay,
        c.libraryAgents.managers.watch.maxRuns
      ),
      ("@weekly", 5, 1)
    )

  test("CORE's budget: defaults under a personal key's limits, each one a setting with an env override"):
    val c = AppConfig.load(env()).acquire.core
    assertEquals(
      (
        c.perMinute.value: Int,
        c.dailyTokens.value: Int,
        c.searchDailyTokens.value: Int,
        c.lookupCost.value: Int,
        c.searchCost.value: Int,
        c.exhaustedPauseSeconds.value: Int,
        c.maxWaitSeconds.value: Int
      ),
      (20, 900, 600, 1, 1, 60, 30)
    )
    assertEquals(c.key, None)
    val e = AppConfig
      .load(
        env(
          "HISTMERSION_ACQUIRE_CORE_DAILY_TOKENS" -> "4500",
          "HISTMERSION_ACQUIRE_CORE_SEARCH_DAILY_TOKENS" -> "3000",
          "HISTMERSION_ACQUIRE_CORE_PER_MINUTE" -> "8",
          "HISTMERSION_ACQUIRE_CORE_API_KEY" -> " k "
        )
      )
      .acquire
      .core
    assertEquals(
      (e.dailyTokens.value: Int, e.searchDailyTokens.value: Int, e.perMinute.value: Int, e.key),
      (4500, 3000, 8, Some("k"))
    )

  test("the autopilot's focus: defaults, the environment and the file"):
    val a = AppConfig.load(env()).agents.autopilot
    assertEquals((a.maxActiveGoals, a.focusRatio, a.maxOpenSubGoals, a.focusQueueShown), (8, 3, 5, 10))
    assertEquals(
      AppConfig.load(env("HISTMERSION_AGENTS_AUTOPILOT_MAX_ACTIVE_GOALS" -> "3")).agents.autopilot.maxActiveGoals,
      3
    )
    val f = confFile("histmersion { agents { autopilot { max-active-goals = 0, focus-ratio = 1 } } }")
    val c = loaded(env(), f).config.agents.autopilot
    assertEquals((c.maxActiveGoals, c.focusRatio, c.ingestPerDay), (0, 1, 20))

  test("user file: env-style strings and plain numbers are accepted where the readers accept them"):
    val f = confFile("""histmersion.server.port = "8125"
                       |histmersion.agents.enabled = "true"
                       |histmersion.periods.periodo-collections = 5
                       |""".stripMargin)
    val c = loaded(env(), f).config
    assertEquals(c.server.port, 8125)
    assertEquals(c.agents.enabled, true)
    assertEquals(c.periods.periodoCollections, "5")

  test("user file: a single value where a block belongs is an error, not a silent wipe of the block"):
    val f = confFile("histmersion.agents = true")
    assertEquals(
      AppConfig.loadWithUserFile(env(), Some(f)).swap.map(_.toVector),
      Right(Vector(Problem.Config.Setting(Problem.SettingKey("histmersion.agents"), Problem.Config.Fault.Block)))
    )

  test("user file: unknown keys are reported as warnings, the rest still applies"):
    val f = confFile("""histmersion.agents.step.max-token = 5
                       |histmersion.server.port = 8124
                       |server.port = 1
                       |""".stripMargin)
    val l = loaded(env(), f)
    assertEquals(l.config.server.port, 8124)
    assertEquals(l.file.unknownKeys, List("histmersion.agents.step.max-token", "server.port"))
    assertEquals(
      l.file.warnings,
      List(
        Problem.Config
          .Setting(Problem.SettingKey("histmersion.agents.step.max-token"), Problem.Config.Fault.Undeclared),
        Problem.Config.Setting(Problem.SettingKey("server.port"), Problem.Config.Fault.OutsideRoot)
      )
    )
    assert(l.file.warnings(1).sentence.contains("settings go under histmersion"), l.file.warnings(1))

  test("claude-code env: the defaults switch features off; nothing about thinking, structured outputs or web fetch"):
    val cc = AppConfig.load(env()).agents.providers.claudeCode
    val set = cc.envChanges.collect { case (k, Some(v)) => k -> v }.toMap
    assertEquals(set.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_ARTIFACT")), Some("1"))
    assert(set.keySet.forall(_.value.startsWith("CLAUDE_CODE_DISABLE_")) && set.values.forall(_.value == "1"), set)
    List(
      "THINKING",
      "ADAPTIVE_THINKING",
      "STRUCTURED_OUTPUTS",
      "WEB_FETCH",
      "REFUSAL_FALLBACK",
      "REFUSAL_RETRY",
      "MODEL_ACCESS_FALLBACK",
      "NONSTREAMING_FALLBACK",
      "NONESSENTIAL_TRAFFIC",
      "ATTACHMENTS"
    )
      .foreach(n => assert(!set.contains(ClaudeCodeConfig.EnvKey(s"CLAUDE_CODE_DISABLE_$n")), n))
    assert(cc.disableSlashCommands.value)

  test("claude-code env: the file overrides a default, \"\" and null remove one, a new name is no unknown setting"):
    val f = confFile("""histmersion.agents.providers.claude-code {
                       |  disable-slash-commands = false
                       |  env { CLAUDE_CODE_DISABLE_CRON = "", CLAUDE_CODE_DISABLE_WORKFLOWS = null, MY_FLAG = "x", CLAUDE_CODE_DISABLE_ARTIFACT = "true" }
                       |}""".stripMargin)
    val l = loaded(env(), f)
    assertEquals(l.file.unknownKeys, Nil)
    val ch = l.config.agents.providers.claudeCode.envChanges.toMap
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_CRON")), Some(None))
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_WORKFLOWS")), Some(None))
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("MY_FLAG")), Some(Some("x")))
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_ARTIFACT")), Some(Some("true")))
    assertEquals(
      ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_BUNDLED_SKILLS")),
      Some(Some("1")),
      "the other defaults stay"
    )
    assert(!l.config.agents.providers.claudeCode.disableSlashCommands.value)

  test("claude-code env: a variable in the server's own environment wins over the file and the default"):
    val f = confFile("""histmersion.agents.providers.claude-code.env { CLAUDE_CODE_DISABLE_CRON = "" }""")
    val l = loaded(
      env(
        "CLAUDE_CODE_DISABLE_CRON" -> "0",
        "CLAUDE_CODE_DISABLE_ARTIFACT" -> "",
        "HISTMERSION_AGENTS_CLAUDE_DISABLE_SLASH_COMMANDS" -> "false"
      ),
      f
    )
    val ch = l.config.agents.providers.claudeCode.envChanges.toMap
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_CRON")), Some(Some("0")))
    assertEquals(ch.get(ClaudeCodeConfig.EnvKey("CLAUDE_CODE_DISABLE_ARTIFACT")), Some(None))
    assert(!l.config.agents.providers.claudeCode.disableSlashCommands.value)

  test("user file: no location at all (HOME unset) is the defaults"):
    val l = AppConfig.loadWithUserFile(env(), None).fold(m => fail(m.sentences.mkString("; ")), identity)
    assertEquals(l.file, UserConfigFile(None, loaded = UserConfigFile.Loaded(false)))

  test("the installer's template reads as a file with no settings"):
    val root = Path.of(sys.props.getOrElse("histmersion.repoRoot", "."))
    val t = root.resolve("scripts/bundle/histmersion.conf.template")
    val l = loaded(env(), t)
    assertEquals(l.file, UserConfigFile(Some(t), loaded = UserConfigFile.Loaded(true)))
    assertEquals(l.config, AppConfig.load(env()))
    val example = Files
      .readAllLines(t)
      .asScala
      .dropWhile(!_.startsWith("# histmersion {"))
      .map(_.stripPrefix("#"))
      .mkString("\n")
    val ex = loaded(env(), confFile(example))
    assertEquals(ex.file.unknownKeys, Nil)
    assertEquals(ex.config.agents.step.maxTokens, 8192)

  test("the env-override layer holds exactly the keys whose ${?VAR} is set"):
    val layer = ConfigLayers.envOverrides(
      ConfigLayers.reference,
      env("HISTMERSION_PORT" -> "9", "ANTHROPIC_API_KEY" -> "k", "UNRELATED" -> "x")
    )
    assertEquals(
      layer.entrySet.asScala.map(_.getKey).toSet,
      Set("histmersion.server.port", "histmersion.agents.providers.anthropic.api-key")
    )
    assertEquals(layer.getString("histmersion.server.port"), "9")

  test("plugins: histmersion.plugins is an open block — no unknown keys, the file and env kept for the host"):
    val f = confFile("""histmersion.plugins {
                       |  order = [keepassxc]
                       |  keepassxc { enabled = true, database = "/x.kdbx", whatever = [1, 2] }
                       |  not-installed { enabled = true }
                       |}
                       |histmersion.server.port = 8125
                       |""".stripMargin)
    val l = loaded(env("SOME_VAR" -> "1"), f)
    assertEquals(l.file.unknownKeys, Nil, "plugin keys are the plugin host's to check")
    assertEquals(l.config.server.port, 8125)
    assertEquals(l.user.getString("histmersion.plugins.keepassxc.database"), "/x.kdbx")
    assertEquals(l.env.getString("SOME_VAR"), "1")
    assertEquals(loaded(env("SOME_VAR" -> "2"), confFile("histmersion.server.port = 1")).env.getString("SOME_VAR"), "2")

  test("plugins: a single value where the plugins block belongs is an error"):
    val f = confFile("histmersion.plugins = true")
    assertEquals(
      AppConfig.loadWithUserFile(env(), Some(f)).swap.map(_.toVector),
      Right(Vector(Problem.Config.Setting(Problem.SettingKey("histmersion.plugins"), Problem.Config.Fault.Block)))
    )

  test("the generic env layer: any defaults tree, only keys that are exactly a set ${?VAR}"):
    val defaults = org.ekrich.config.ConfigFactory.parseString(
      "max-items = 5\nmax-items = ${?P_MAX}\nname = n\nname = ${?P_NAME}\npath = \"a/\"${?P_SUB}\nnested { x = 1, x = ${?P_X} }"
    )
    val layer = EnvOverrides.layer(defaults, env("P_MAX" -> "9", "P_X" -> "2", "P_SUB" -> "b", "HOME" -> "/h"))
    assertEquals(
      layer.entrySet.asScala.map(_.getKey).toSet,
      Set("max-items", "nested.x"),
      "a derived value (path) and the variables themselves are no override"
    )
    assertEquals(layer.getString("max-items"), "9")
    assertEquals(EnvOverrides.layer(defaults, env()).isEmpty, true)

  test("a variable that overrides a list gives its comma-separated elements; one that overrides text stays whole"):
    val defaults = org.ekrich.config.ConfigFactory.parseString(
      "hosts = [\"127.0.0.1\"]\nhosts = ${?P_HOSTS}\nname = \"a,b\"\nname = ${?P_NAME}"
    )
    val layer = EnvOverrides.layer(defaults, env("P_HOSTS" -> " 127.0.0.1, ,100.101.102.103 ", "P_NAME" -> "x, y"))
    assertEquals(layer.getStringList("hosts").asScala.toList, List("127.0.0.1", "100.101.102.103"))
    assertEquals(layer.getString("name"), "x, y")
    assertEquals(
      EnvOverrides.layer(defaults, env("P_HOSTS" -> "0.0.0.0")).getStringList("hosts").asScala.toList,
      List("0.0.0.0")
    )

  test("a variable the process itself has set is still read as the list it overrides, from the given environment"):
    val defaults = org.ekrich.config.ConfigFactory.parseString("hosts = [\"127.0.0.1\"]\nhosts = ${?HOME}")
    val layer = EnvOverrides.layer(defaults, env("HOME" -> "127.0.0.1,::1"))
    assertEquals(layer.getStringList("hosts").asScala.toList, List("127.0.0.1", "::1"))
    assertEquals(EnvOverrides.layer(defaults, env()).isEmpty, true)
    val filed = org.ekrich.config.ConfigFactory.parseString("hosts = \"0.0.0.0\"").resolve()
    assertEquals(EnvOverrides.textAsLists(defaults, filed).getStringList("hosts").asScala.toList, List("0.0.0.0"))

  test("only a list a variable can set is read from text; a list no variable sets keeps its text"):
    val defaults = org.ekrich.config.ConfigFactory.parseString("hosts = []\nhosts = ${?P_HOSTS}\nregions = [\"a 1,2\"]")
    val filed = org.ekrich.config.ConfigFactory.parseString("hosts = \"a, b\"\nregions = \"b 3,4\"").resolve()
    val read = EnvOverrides.textAsLists(defaults, filed)
    assertEquals(read.getStringList("hosts").asScala.toList, List("a", "b"))
    assertEquals(read.getString("regions"), "b 3,4")

  test("HISTMERSION_BIND: one address and several comma-separated are the server's hosts"):
    assertEquals(
      AppConfig.load(env("HISTMERSION_BIND" -> "127.0.0.1")).server.host,
      NonEmptyVector.of(ServerConfig.Host("127.0.0.1"))
    )
    assertEquals(
      AppConfig.load(env("HISTMERSION_BIND" -> "127.0.0.1, 100.101.102.103")).server.host,
      NonEmptyVector.of(ServerConfig.Host("127.0.0.1"), ServerConfig.Host("100.101.102.103"))
    )
    assertEquals(
      AppConfig.loadWithUserFile(env("HISTMERSION_BIND" -> "0.0.0.0"), None).map(_.config.server.host),
      Right(NonEmptyVector.of(ServerConfig.Host("0.0.0.0")))
    )

  test("server.host in a config file: one address, several comma-separated, or a list"):
    def hosts(text: String) = loaded(env(), confFile(s"histmersion.server.host = $text")).config.server.host
    assertEquals(hosts("\"127.0.0.1\""), NonEmptyVector.of(ServerConfig.Host("127.0.0.1")))
    assertEquals(
      hosts("\"127.0.0.1,100.101.102.103\""),
      NonEmptyVector.of(ServerConfig.Host("127.0.0.1"), ServerConfig.Host("100.101.102.103"))
    )
    assertEquals(
      hosts("[\"127.0.0.1\", \"::1\"]"),
      NonEmptyVector.of(ServerConfig.Host("127.0.0.1"), ServerConfig.Host("::1"))
    )
    assertEquals(
      loaded(env("HISTMERSION_BIND" -> "0.0.0.0"), confFile("histmersion.server.host = [\"::1\"]")).config.server.host,
      NonEmptyVector.of(ServerConfig.Host("0.0.0.0")),
      "the variable beats the file"
    )

  test("the cache directory: XDG_CACHE_HOME, else ~/.cache, on every platform (#1403)"):
    def e(kv: (String, String)*): UserPaths.Lookup =
      k => kv.toMap.get(k.value).map(Environment.VariablesValue(_))
    assertEquals(UserPaths.cacheDir(e("HOME" -> "/Users/u")), Some(Path.of("/Users/u/.cache/histmersion")))
    assertEquals(
      UserPaths.cacheDir(e("HOME" -> "/home/u", "XDG_CACHE_HOME" -> "/xc")),
      Some(Path.of("/xc/histmersion"))
    )
    assertEquals(
      UserPaths.cacheDir(e("HOME" -> "/home/u", "XDG_CACHE_HOME" -> " ")),
      Some(Path.of("/home/u/.cache/histmersion"))
    )
    assertEquals(UserPaths.cacheDir(e()), None)

  test("the config file location: HISTMERSION_CONFIG, else XDG_CONFIG_HOME (default ~/.config) on every platform"):
    def e(kv: (String, String)*): UserPaths.Lookup =
      k => kv.toMap.get(k.value).map(Environment.VariablesValue(_))
    assertEquals(
      UserPaths.configFile(e("HOME" -> "/Users/u")),
      Some(Path.of("/Users/u/.config/histmersion/histmersion.conf"))
    )
    assertEquals(
      UserPaths.configFile(e("HOME" -> "/Users/u", "HISTMERSION_DATA_DIR" -> "/d")),
      Some(Path.of("/Users/u/.config/histmersion/histmersion.conf")),
      "the data dir never moves it"
    )
    assertEquals(
      UserPaths.configFile(e("HOME" -> "/Users/u", "HISTMERSION_CONFIG" -> "~/h.conf")),
      Some(Path.of("/Users/u/h.conf"))
    )
    assertEquals(
      UserPaths.configFile(e("HOME" -> "/home/u", "XDG_CONFIG_HOME" -> "/x")),
      Some(Path.of("/x/histmersion/histmersion.conf"))
    )
    assertEquals(UserPaths.configFile(e()), None)
    assertEquals(
      UserPaths.dataDir(
        RuntimeConfig.DataDir(""),
        e("HOME" -> "/home/u", "XDG_DATA_HOME" -> "/xd"),
        UserPaths.OsName("Linux")
      ),
      Some(Path.of("/xd/histmersion"))
    )
    assertEquals(
      UserPaths.dataDir(RuntimeConfig.DataDir("/own"), e("HOME" -> "/home/u"), UserPaths.OsName("Linux")),
      Some(Path.of("/own"))
    )

  test("the map's geo feed has its own cap, above a listing page: a range draws every state in it"):
    val c = AppConfig.load()
    assertEquals(c.places.geoMaxLimit, 2000)
    assert(c.places.geoMaxLimit.value > c.limits.maxPage.value)
    val p = c.places.copy(geoMaxLimit = PlacesConfig.GeoLimit(2000))
    assertEquals(p.geoLimit(Some(PlacesConfig.GeoLimit(400)), PlacesConfig.GeoLimit(100)), 400)
    assertEquals(
      p.geoLimit(Some(PlacesConfig.GeoLimit(1744)), PlacesConfig.GeoLimit(100)),
      1744
    )
    assertEquals(p.geoLimit(Some(PlacesConfig.GeoLimit(5000)), PlacesConfig.GeoLimit(100)), 2000)
    assertEquals(p.geoLimit(None, PlacesConfig.GeoLimit(100)), 100)
    assertEquals(p.geoLimit(Some(PlacesConfig.GeoLimit(0)), PlacesConfig.GeoLimit(100)), 100)
    assertEquals(p.geoLimit(Some(PlacesConfig.GeoLimit(-3)), PlacesConfig.GeoLimit(100)), 100)
    assertEquals(
      c.places
        .copy(geoMaxLimit = PlacesConfig.GeoLimit(0))
        .geoLimit(Some(PlacesConfig.GeoLimit(50)), PlacesConfig.GeoLimit(100)),
      1
    )

  test("no hardcoded ports or CDN hosts in src/main (only reference.conf may carry them)"):
    val root = Path.of(sys.props.getOrElse("histmersion.repoRoot", "."))
    val offenders = Files
      .walk(root.resolve("modules"))
      .iterator
      .asScala
      .filter(p => p.toString.contains("/src/main/") && !p.toString.contains("/vendor/"))
      .filter(p => p.toString.matches(""".*\.(scala|js|html|css)$"""))
      .filter(p => Files.readString(p).matches("""(?s).*(\b(8000|8100|5432)\b|unpkg\.com|localhost:\d+).*"""))
      .map(root.relativize)
      .toList
    assertEquals(offenders, Nil, "move these constants to reference.conf")

  test("plan pools' scheduled reads: the defaults, 0 as off from the environment, a negative value refused"):
    val q = AppConfig.load(env()).agents.quota
    assertEquals(minutes(q.claudePlan.refreshEveryMinutes), Some(180))
    assertEquals(minutes(q.chatgptPlan.refreshEveryMinutes), Some(30))
    val off = AppConfig.load(env("HISTMERSION_AGENTS_CLAUDE_PLAN_REFRESH_EVERY_MINUTES" -> "0")).agents.quota.claudePlan
    assertEquals(off.refreshEveryMinutes, ScheduledRefresh.Off)
    val e = intercept[Raised](AppConfig.load(env("HISTMERSION_AGENTS_CHATGPT_PLAN_REFRESH_EVERY_MINUTES" -> "-1")))
    e.problems.toVector match
      case Vector(Problem.Invalid.Malformed(t, _, raw, _)) =>
        assertEquals((s"$t", s"$raw"), ("RefreshIntervalMinutes", "-1"))
      case other => fail(s"not refused: $other")
    assert(e.getMessage.contains("'-1' is not a refresh interval in minutes"), e.getMessage)

  test("publishers that refuse scripts: the shipped hosts, replaced from the environment, none when empty"):
    val shipped = AppConfig.load(env()).acquire.landing.refusingHosts
    assert(
      List("degruyter.com", "degruyterbrill.com", "mdpi.com", "stockholmuniversitypress.se").forall(shipped.contains),
      shipped
    )
    assertEquals(
      AppConfig
        .load(env("HISTMERSION_ACQUIRE_LANDING_BROWSER_DOWNLOAD_HOSTS" -> "Example.org, b.example "))
        .acquire
        .landing
        .refusingHosts,
      List("example.org", "b.example")
    )
    assertEquals(
      AppConfig.load(env("HISTMERSION_ACQUIRE_LANDING_BROWSER_DOWNLOAD_HOSTS" -> "")).acquire.landing.refusingHosts,
      Nil
    )

  test("the schedule from config minutes: 0 is off, a negative number is refused"):
    assertEquals(ScheduledRefresh.fromMinutes(Minutes(0)), Right(ScheduledRefresh.Off))
    assertEquals(ScheduledRefresh.fromMinutes(Minutes(30)).map(minutes), Right(Some(30)))
    ScheduledRefresh.fromMinutes(Minutes(-5)) match
      case Left(Problem.Invalid.Malformed(t, _, raw, _)) =>
        assertEquals((s"$t", s"$raw"), ("RefreshIntervalMinutes", "-5"))
      case other => fail(s"not refused: $other")

  test("a setting missing from the settings is reported as missing, at its key"):
    val merged = ConfigLayers
      .merged(ConfigLayers.reference, org.ekrich.config.ConfigFactory.empty, env())
      .withoutPath("histmersion.server.port")
    val missing = Problem.Invalid.Missing.here(Problem.Field("histmersion.server.port"))
    assertEquals(AppConfig.fromMerged(merged).swap.map(_.toVector), Right(Vector(missing)))
    assertEquals(missing.sentence, "histmersion.server.port is required")

  test("a missing key is missing whichever way the reader says it: KeyNotFound (derived) or Missing (hand-written)"):
    import hearth.kindlings.sconfigderivation.ConfigDecodingError
    val missing = Vector(Problem.Invalid.Missing.here(Problem.Field("histmersion.server.port")))
    assertEquals(ConfigLayers.describe(ConfigDecodingError.KeyNotFound(List("server"), "port")).toVector, missing)
    assertEquals(
      ConfigLayers.describe(ConfigDecodingError.KeyNotFound(List("server"), "port", Set("ports"))).toVector,
      missing
    )
    assertEquals(ConfigLayers.describe(ConfigDecodingError.Missing(List("server"), "port")).toVector, missing)
    assertEquals(ConfigLayers.describe(ConfigDecodingError.Missing(List("server", "port"), "port")).toVector, missing)

  test("user file: a setting of a few named values reads from its plain string, as written before (no `type` block)"):
    val f = confFile("""histmersion {
      basemap.bathymetry.source = gebco
      agents.review.final-panel = always
      agents.quota.claude-plan.refresh-every-minutes = 0
    }""")
    val c = loaded(env(), f).config
    assertEquals(c.basemap.bathymetry.source, SeaFloorSource.Gebco)
    assertEquals(c.researchAgents.review.finalPanelMode, FinalPanel.Always)
    assertEquals(c.agents.quota.claudePlan.refreshEveryMinutes, ScheduledRefresh.Off)
    val wrong = confFile("histmersion.basemap.bathymetry.source = srtm")
    assert(AppConfig.loadWithUserFile(env(), Some(wrong)).isLeft, "an unknown sea floor is refused")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def minutes(s: ScheduledRefresh): Option[Int] = s match
    case ScheduledRefresh.Every(i) => Some(i.value)
    case ScheduledRefresh.Off      => None
