package com.histmersion
package plugins.aicli

import domain.kernel.problem.Problems
import kernel.Newtype
import plugin.api.{AiFailure, AiRuntime, AiTurn, Json, Plugin, Registry, Settings}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.CopyLimit
import util.plugins.guard.GrantedAiRun
import util.process.Run
import util.storage.Root

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.util.Random

final class PlanReadSuite extends FunSuite:
  import PlanReadSuite.*

  test("claude: the probe runs one minimal turn and every rate_limit_event window is a reading (master §3a P1)"):
    val record = ClaudeCodeKitSuite.Record.named("plan-claude")
    val read = record.claude(Vector(ClaudeCodeSuite.Init, RateLimit, ClaudeCodeSuite.Success))
    assertEquals(
      read.map(_.map(_.windows.map(shown).toSet)),
      Right(Right(Set("claude five_hour 12.0 1791236400 allowed -", "claude seven_day 42.0 1791522000 allowed -")))
    )
    assertEquals(record.read("stdin"), "quota")
    val args = record.lines("args")
    assertEquals(args.take(3), Vector("-p", "--output-format", "stream-json"))
    assertEquals(args(args.indexOf("--model") + 1), "haiku")
    assertEquals(args(args.indexOf("--max-turns") + 1), "1")
    val env = record.environment
    assertEquals(env.get("CLAUDE_CODE_MAX_OUTPUT_TOKENS"), Some("16"))
    assertEquals(env.get("ANTHROPIC_API_KEY"), Some("<unset>"))
    assertEquals(env.get("HISTMERSION_RUN_TOKEN"), Some("<unset>"))
    assertEquals(env.get("HISTMERSION_QUOTA_URL"), Some("<unset>"))

  test("claude: a rejected representative window without unifiedWindows is a refused reading"):
    val rejected =
      """{"type":"rate_limit_event","rate_limit_info":{"status":"rejected","resetsAt":1791236400,"rateLimitType":"five_hour"}}"""
    val read = ClaudeCodeKitSuite.Record.named("plan-rejected").claude(Vector(rejected, ClaudeCodeSuite.Success))
    assertEquals(
      read.map(_.map(_.windows.map(shown))),
      Right(Right(Vector("claude five_hour 100.0 1791236400 refused -")))
    )

  test("claude: the plan's usage limit in place of a reading is the usage_limit window, refused, with its reset"):
    val limited =
      """{"type":"result","subtype":"error_during_execution","is_error":true,"result":"Claude AI usage limit reached|1791240000","num_turns":1}"""
    val read = ClaudeCodeKitSuite.Record.named("plan-limited").claude(Vector(limited))
    assertEquals(
      read.map(_.map(_.windows.map(shown))),
      Right(Right(Vector("claude usage_limit 100.0 1791240000 refused -")))
    )
    val bare = """{"type":"result","subtype":"error_during_execution","is_error":true,"result":"usage limit reached"}"""
    assertEquals(
      ClaudeCodeKitSuite.Record.named("plan-bare").claude(Vector(bare)).map(_.map(_.windows.map(shown))),
      Right(Right(Vector("claude usage_limit 100.0 - refused -")))
    )

  test("claude: a probe that answers without any reading is a failure naming its exit and what it said"):
    val prose = """{"type":"result","subtype":"success","is_error":false,"result":"quota is fine","num_turns":1}"""
    ClaudeCodeKitSuite.Record.named("plan-prose").claude(Vector(prose)) match
      case Right(Left(AiFailure.Unusable(command, reason))) =>
        assertEquals(command, ClaudeCodeSettings.command)
        assertEquals(reason.plain, "the plan probe exited 0 without a reading: quota is fine")
      case other => fail(s"expected the probe's failure, got ${other.toString}")

  test("codex: initialize, initialized, the read and nothing else, on the runs' CODEX_HOME, with no API key"):
    val record = ClaudeCodeKitSuite.Record.named("plan-codex")
    val trees = CliClientsSuite.generated("plan-codex")
    val started = System.nanoTime()
    val read = record.codex(Vector(Answered(Captured)), trees)
    val millis = (System.nanoTime() - started) / 1000000L
    assertEquals(record.read("input"), "open\n")
    assert(millis < 8000L, s"the app-server was stopped only after $millis ms")
    assertEquals(
      read.map(_.map(_.windows.map(shown).toSet)),
      Right(
        Right(Set("codex 10080m 100.0 1791625500 refused -", "gpt-reserve 10080m 0.0 1791826560 allowed gpt-5.6-luna"))
      )
    )
    assertEquals(read.map(_.map(_.refusal.map(_.reason))), Right(Right(Some(CodexRateLimits.ordinaryUseRefused))))
    assertEquals(read.map(_.map(_.kind)), Right(Right(Some(AiRuntime.Plan.Kind("prolite")))))
    val sent = record.lines("stdin")
    assertEquals(sent, CodexRateLimits.requests)
    assert(!sent.exists(line => line.contains("Credit") || line.contains("consume")), sent)
    assertEquals(record.lines("args"), Vector("app-server"))
    val env = record.environment
    assertEquals(env.get("CODEX_HOME"), Some(s"${trees.path}/codex/home"))
    assertEquals(env.get("OPENAI_API_KEY"), Some("<unset>"))
    assertEquals(env.get("CODEX_API_KEY"), Some("<unset>"))

  test("codex: a plan whose primary is the 5-hour window and secondary the week, with no refusal"):
    val result =
      """{"rateLimits":{"limitId":"codex","primary":{"usedPercent":2,"windowDurationMins":300,"resetsAt":1790552145},"secondary":{"usedPercent":0,"windowDurationMins":10080,"resetsAt":1791138940},"planType":"plus","rateLimitReachedType":null}}"""
    val read =
      ClaudeCodeKitSuite.Record
        .named("plan-plus")
        .codex(Vector(Answered(result)), CliClientsSuite.generated("plan-plus"))
    assertEquals(read.map(_.map(_.windows.map(_.kind.plain).toSet)), Right(Right(Set("300m", "10080m"))))
    assertEquals(read.map(_.map(_.refusal)), Right(Right(None)))

  test("codex: an app-server that answers no read, or answers it with an error, is a failure"):
    val exiting = ClaudeCodeKitSuite.Record.named("plan-silent")
    exiting.wrote(name = "exits", text = "")
    val silent =
      exiting.codex(Vector("""{"jsonrpc":"2.0","id":1,"result":{}}"""), CliClientsSuite.generated("plan-silent"))
    assert(silent.exists(_.left.exists(_.toString.contains("without answering account/rateLimits/read"))), silent)
    val refused = ClaudeCodeKitSuite.Record
      .named("plan-error")
      .codex(
        Vector("""{"jsonrpc":"2.0","id":2,"error":{"code":-32600,"message":"not signed in"}}"""),
        CliClientsSuite.generated("plan-error")
      )
    assert(refused.exists(_.left.exists(_.toString.contains("not signed in"))), refused)

  test("claude: the login is `claude auth status`, with no API key and nothing on its input (master's claudeLogin)"):
    val record = ClaudeCodeKitSuite.Record.named("login-plan")
    val login = record.claudeLogin("""{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":"max"}""")
    assertEquals(
      login,
      Right(Right(AiRuntime.Login.Present(AiFailure.Reason("logged in (claude.ai, plan max)"))))
    )
    assertEquals(record.lines("args"), Vector("auth", "status"))
    assertEquals(record.read("stdin"), "")
    assertEquals(record.environment.get("ANTHROPIC_API_KEY"), Some("<unset>"))
    assertEquals(record.environment.get("ANTHROPIC_AUTH_TOKEN"), Some("<unset>"))

  test("claude: logged out, or on an API key where the plan is wanted, is a missing login; no JSON is unknown"):
    val record = ClaudeCodeKitSuite.Record.named("login-missing")
    assertEquals(
      record.claudeLogin("""{"loggedIn":false}"""),
      Right(Right(AiRuntime.Login.Missing(ClaudeLogin.notLoggedIn)))
    )
    assertEquals(
      record.claudeLogin("""{"loggedIn":true,"authMethod":"api_key"}"""),
      Right(
        Right(
          AiRuntime.Login.Missing(
            AiFailure.Reason(
              "logged in with an API key (api_key), not a Claude plan — log in with your Claude account, or set use-api-key"
            )
          )
        )
      )
    )
    val unreadable = record.claudeLogin("Not logged in")
    assert(unreadable.exists(_.left.exists(_.toString.contains("did not answer JSON: Not logged in"))), unreadable)

  test("codex: the login is a login file in the runs' Codex home, looked up and never read"):
    val record = ClaudeCodeKitSuite.Record.named("login-codex")
    val trees = CliClientsSuite.generated("login-codex")
    trees.removed("codex/home/auth.json")
    assertEquals(record.codexLogin(trees), Right(Right(AiRuntime.Login.Missing(CodexRuntime.noLogin))))
    trees.wrote(name = "codex/home/auth.json", text = "{}")
    assertEquals(
      record.codexLogin(trees),
      Right(Right(AiRuntime.Login.Present(AiFailure.Reason("the runs' Codex home has a login"))))
    )

  test("law: a rate_limit_event's windows read back exactly as they were written"):
    val random = Random(20261220L)
    (1 to 500).foreach { _ =>
      val windows = claudeWindows(random)
      val event = Json.obj(
        Vector(
          "type" -> Json.string("rate_limit_event"),
          "rate_limit_info" -> Json.obj(
            Vector(
              "status" -> Json.string("allowed"),
              "unifiedWindows" -> Json.obj(
                windows.map(window =>
                  window.kind.plain -> Json.obj(
                    Vector("utilization" -> Json.number(BigDecimal(window.used.plain) / 100)) ++
                      window.resetsAt.toVector.map(reset => "resetsAt" -> Json.number(BigDecimal(reset.plain)))
                  )
                )
              )
            )
          )
        )
      )
      assertEquals(ClaudeStream.parse(Vector(event.render), "").windows, windows)
    }

  test("law: an app-server read's buckets read back exactly as they were written"):
    val random = Random(20261221L)
    (1 to 500).foreach { _ =>
      val plan = codexPlan(random)
      val result = Json.obj(
        Vector(
          "rateLimitsByLimitId" -> Json.obj(
            plan.windows.zipWithIndex.map((window, index) =>
              s"bucket$index" -> Json.obj(
                Vector(
                  "limitId" -> Json.string(window.limit.plain),
                  "normalModelSlug" -> window.model.fold(Json.nullValue)(model => Json.string(model.plain)),
                  "primary" -> Json.obj(
                    Vector(
                      "usedPercent" -> Json.number(BigDecimal(window.used.plain)),
                      "windowDurationMins" -> Json.number(BigDecimal(window.kind.plain.dropRight(1)))
                    ) ++ window.resetsAt.toVector.map(reset => "resetsAt" -> Json.number(BigDecimal(reset.plain)))
                  ),
                  "secondary" -> Json.nullValue,
                  "planType" -> plan.kind.fold(Json.nullValue)(kind => Json.string(kind.plain)),
                  "rateLimitReachedType" ->
                    (if window.state == AiRuntime.Plan.Window.State.Refused then Json.string("rate_limit_reached")
                     else Json.nullValue)
                )
              )
            )
          ),
          "ordinaryUsageAllowed" -> Json.boolean(plan.refusal.isEmpty)
        )
      )
      assertEquals(CodexRateLimits(result).plan, plan)
    }

object PlanReadSuite:
  private object Text extends Newtype[String, Pure]:
    def root(text: String): Root = Root.lift.carried(carry(text))

  val RateLimit: String =
    """{"type":"rate_limit_event","rate_limit_info":{"status":"allowed","resetsAt":1791236400,"rateLimitType":"five_hour","overageStatus":"rejected","overageDisabledReason":"org_level_disabled","isUsingOverage":false,"unifiedWindows":{"five_hour":{"utilization":0.12,"resetsAt":1791236400},"seven_day":{"utilization":0.42,"resetsAt":1791522000}}},"uuid":"u","session_id":"s"}"""

  val Captured: String =
    """{"ordinaryUsageAllowed":false,"rateLimits":{"limitId":"codex","limitName":null,"normalModelSlug":null,"primary":{"usedPercent":100,"windowDurationMins":10080,"resetsAt":1791625500},"secondary":null,"credits":null,"planType":"prolite","rateLimitReachedType":"rate_limit_reached"},"rateLimitsByLimitId":{"codex":{"limitId":"codex","limitName":null,"normalModelSlug":null,"primary":{"usedPercent":100,"windowDurationMins":10080,"resetsAt":1791625500},"secondary":null,"credits":null,"planType":"prolite","rateLimitReachedType":"rate_limit_reached"},"base_model_inference":{"limitId":"gpt-reserve","limitName":"base_model_inference","normalModelSlug":"gpt-5.6-luna","primary":{"usedPercent":0,"windowDurationMins":10080,"resetsAt":1791826560},"secondary":null,"credits":null,"planType":"prolite","rateLimitReachedType":null}},"rateLimitResetCredits":{"availableCount":1,"credits":null},"accountId":null,"rateLimitUpsell":{"cta":"reset_usage"}}"""

  def Answered(result: String): String =
    s"""{"jsonrpc":"2.0","id":1,"result":{"userAgent":"stub"}}\n{"jsonrpc":"2.0","id":2,"result":$result}"""

  def request: AiRuntime.Plan.Request =
    AiRuntime.Plan.Request(AiTurn.Request.Model("haiku"), AiTurn.Request.MaxTokens(16), Plugin.Failure.Seconds(10L))

  def shown(window: AiRuntime.Plan.Window): String =
    val state = window.state match
      case AiRuntime.Plan.Window.State.Allowed => "allowed"
      case AiRuntime.Plan.Window.State.Refused => "refused"
    Vector(
      window.limit.plain,
      window.kind.plain,
      window.used.plain.toString,
      window.resetsAt.fold("-")(_.plain.toString),
      state,
      window.model.fold("-")(_.plain)
    ).mkString(" ")

  private def percent(random: Random^): AiRuntime.Plan.Window.Used =
    AiRuntime.Plan.Window.Used.of((BigDecimal(random.nextInt(12001)) / 100).toDouble)

  private def reset(random: Random^): Option[AiFailure.EpochSeconds] =
    Option.when(random.nextBoolean())(AiFailure.EpochSeconds.of(1790000000L + random.nextInt(9000000).toLong))

  def claudeWindows(random: Random^): Vector[AiRuntime.Plan.Window] =
    random
      .shuffle(Vector("five_hour", "seven_day", "seven_day_opus", "seven_day_sonnet"))
      .take(1 + random.nextInt(4))
      .map(kind =>
        AiRuntime.Plan.Window(
          ClaudeRateLimit.claude,
          AiRuntime.Plan.Window.Kind.of(kind),
          None,
          percent(random),
          reset(random),
          AiRuntime.Plan.Window.State.Allowed
        )
      )

  def codexPlan(random: Random^): AiRuntime.Plan =
    val windows = (0 until 1 + random.nextInt(4)).toVector.map { index =>
      val own = index > 0 && random.nextBoolean()
      AiRuntime.Plan.Window(
        if own then AiRuntime.Plan.Window.Limit.of(s"reserve-$index") else AiRuntime.Plan.Window.Limit("codex"),
        AiRuntime.Plan.Window.Kind.of(s"${Vector(300, 1440, 10080)(random.nextInt(3))}m"),
        Option.when(own)(AiTurn.Request.Model.of(s"gpt-model-$index")),
        percent(random),
        reset(random),
        if random.nextBoolean() then AiRuntime.Plan.Window.State.Refused else AiRuntime.Plan.Window.State.Allowed
      )
    }
    AiRuntime.Plan(
      windows,
      Option.when(random.nextBoolean())(AiRuntime.Plan.Refusal(CodexRateLimits.ordinaryUseRefused, None)),
      Option.when(random.nextBoolean())(AiRuntime.Plan.Kind.of(Vector("plus", "pro", "prolite")(random.nextInt(3))))
    )

  private def run(
      plugin: String,
      provider: String,
      block: String,
      trees: Option[String],
      home: String
  ): Either[Problems, Either[AiFailure, AiRuntime.Plan]] =
    harnessed(plugin = plugin, block = block, trees = trees, home = home)((harness, runtimes) =>
      harness.plan(Registry.Id.of(provider), request, runtimes)
    )

  private def loggedIn(
      plugin: String,
      provider: String,
      block: String,
      trees: Option[String],
      home: String
  ): Either[Problems, Either[AiFailure, AiRuntime.Login]] =
    harnessed(plugin = plugin, block = block, trees = trees, home = home)((harness, runtimes) =>
      harness.login(Registry.Id.of(provider), AiRuntime.Login.Request(Plugin.Failure.Seconds(10L)), runtimes)
    )

  private def harnessed[A](plugin: String, block: String, trees: Option[String], home: String)(
      use: (PluginHarness, PluginHarness.Runtimes) => Either[Problems, A]
  ): Either[Problems, A] =
    PluginHarness
      .run(
        Plugin.Info.Id.of(plugin),
        PluginHarness.Block.lift.carried(Settings.Text("")),
        HttpMode.offline,
        PluginHarness.Site(
          Map.empty,
          Clock.fixed(Instant.parse("2026-12-20T06:00:00Z"), ZoneOffset.UTC),
          Duration.ofSeconds(60),
          ClaudeCodeKitSuite.loader,
          PluginHarness.Host.of(block),
          CopyLimit(1048576L)
        )
      )(harness =>
        use(
          harness,
          PluginHarness.Runtimes(
            trees.map(Text.root),
            Text.root(home),
            GrantedAiRun.Bounds(Run.Output(1048576), Run.Output(4000), Run.Grace(2000L), Run.Grace(2000L), Vector.empty)
          )
        )
      )
      .flatten

  extension (record: ClaudeCodeKitSuite.Record)
    def claudeLogin(answer: String): Either[Problems, Either[AiFailure, AiRuntime.Login]] =
      record.wrote(name = "stream.jsonl", text = answer)
      loggedIn(
        plugin = "ai-claude-code",
        provider = "claude-code",
        block = s"""histmersion.agents.providers.claude-code {
           |  command = "${CliClientsSuite.wrapper(record)}"
           |  config-dir = ""
           |  extra-args = ""
           |  use-api-key = false
           |  allow-non-loopback = false
           |  timeout-seconds = 10
           |  disable-slash-commands = true
           |}""".stripMargin,
        trees = None,
        home = record.path
      )

    def codexLogin(trees: ClaudeCodeKitSuite.Record): Either[Problems, Either[AiFailure, AiRuntime.Login]] =
      loggedIn(
        plugin = "ai-codex",
        provider = "codex",
        block = s"""histmersion.agents.providers.codex {
           |  command = "${CliClientsSuite.wrapper(record, ClaudeCodeKitSuite.appServer)}"
           |  home = ""
           |  use-api-key = false
           |  timeout-seconds = 10
           |}""".stripMargin,
        trees = Some(trees.path),
        home = record.path
      )

    def claude(stream: Vector[String]): Either[Problems, Either[AiFailure, AiRuntime.Plan]] =
      record.wrote(name = "stream.jsonl", text = stream.mkString("\n"))
      run(
        plugin = "ai-claude-code",
        provider = "claude-code",
        block = s"""histmersion.agents.providers.claude-code {
           |  command = "${ClaudeCodeKitSuite.script}"
           |  config-dir = ""
           |  extra-args = ""
           |  use-api-key = false
           |  allow-non-loopback = false
           |  timeout-seconds = 10
           |  disable-slash-commands = true
           |  env {
           |    FAKE_RECORD = "${record.path}"
           |    FAKE_STREAM = "${record.path}/stream.jsonl"
           |    FAKE_SLEEP = ""
           |  }
           |}""".stripMargin,
        trees = None,
        home = record.path
      )

    def codex(
        stream: Vector[String],
        trees: ClaudeCodeKitSuite.Record
    ): Either[Problems, Either[AiFailure, AiRuntime.Plan]] =
      record.wrote(name = "stream.jsonl", text = stream.mkString("\n"))
      run(
        plugin = "ai-codex",
        provider = "codex",
        block = s"""histmersion.agents.providers.codex {
           |  command = "${CliClientsSuite.wrapper(record, ClaudeCodeKitSuite.appServer)}"
           |  home = ""
           |  use-api-key = false
           |  timeout-seconds = 10
           |}""".stripMargin,
        trees = Some(trees.path),
        home = record.path
      )
