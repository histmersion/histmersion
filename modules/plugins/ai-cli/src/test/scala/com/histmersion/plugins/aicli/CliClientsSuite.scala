package com.histmersion
package plugins.aicli

import domain.kernel.problem.Problems
import kernel.Newtype
import plugin.api.{
  AiCapabilities,
  AiFailure,
  AiMessage,
  AiRun,
  AiRuntime,
  AiTool,
  AiTurn,
  AiUsage,
  Http,
  Plugin,
  Registry,
  Settings
}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.CopyLimit
import util.plugins.guard.GrantedAiRun
import util.process.{Argument, Processes, ProcessSession, Run, Tool}
import util.storage.Root

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class CliClientsSuite extends FunSuite:
  import CliClientsSuite.*

  test(
    "codex: the role's profile, the schema, an empty cwd, CODEX_HOME = the generated home, no API key, the run token"
  ):
    val record = ClaudeCodeKitSuite.Record.named("codex-ok")
    val trees = generated("codex-ok")
    val ran = record.ran(Runtime.Codex, CodexOk, step(Some("article-skeptic"), "gpt-5.6"), trees)
    assertEquals(ran.map(_.map(_.answer)), Right(Right(Some(AiRuntime.Ran.Answer.of(ProbeAnswer)))))
    assertEquals(ran.map(_.map(_.finish)), Right(Right(AiRuntime.Finish.Answered)))
    assertEquals(ran.map(_.map(_.usage)), Right(Right(usage(input = 1200L, output = 60L, read = 800L, written = 0L))))
    assertEquals(ran.map(_.map(calls)), Right(Right(Vector("get_source" -> "# X 2020"))))
    val args = record.lines("args")
    assertEquals(args.take(4), Vector("exec", "--json", "-p", "article-skeptic"))
    assertEquals(args(args.indexOf("-m") + 1), "gpt-5.6")
    assert(args.contains("--output-schema") && args.contains("--skip-git-repo-check") && args.lastOption.contains("-"))
    assertEquals(record.read("output-schema.json"), StrictSchema)
    assert(record.read("output-schema.json").contains("\"additionalProperties\":false"))
    assert(!args.contains("--ephemeral"), "the rollout keeps the run's rate-limit snapshot")
    val env = record.environment
    assertEquals(env.get("CODEX_HOME"), Some(s"${trees.path}/codex/home"))
    assertEquals(env.get("OPENAI_API_KEY"), Some("<unset>"))
    assertEquals(env.get("CODEX_API_KEY"), Some("<unset>"))
    assertEquals(env.get("HISTMERSION_RUN_TOKEN"), Some("hmrt_1"))
    assertEquals(record.read("cwd").trim, "", "no project AGENTS.md or .codex/ can be read")
    assertEquals(record.read("stdin"), "USER <article>data</article>")

  test("codex: a usage limit is the plan's limit; a missing profile says to generate"):
    val limited = ClaudeCodeKitSuite.Record
      .named("codex-limit")
      .ran(Runtime.Codex, CodexLimit, step(Some("article-skeptic"), "gpt-5.6"), generated("codex-limit"))
    assertEquals(limited, Right(Left(AiFailure.Limited(None))))
    ClaudeCodeKitSuite.Record
      .named("codex-bare")
      .ran(
        Runtime.Codex,
        CodexOk,
        step(Some("article-skeptic"), "x"),
        ClaudeCodeKitSuite.Record.named("codex-empty")
      ) match
      case Right(Left(AiFailure.Unusable(_, reason))) =>
        assert(reason.plain.contains("histmersion agent generate"), reason)
      case other => fail("not refused for its missing profile", clues(other))

  test("codex: an answer that is not the schema's JSON reaches the host as said, for its validator"):
    val ran = ClaudeCodeKitSuite.Record
      .named("codex-prose")
      .ran(Runtime.Codex, CodexProse, step(Some("article-skeptic"), "m"), generated("codex-prose"))
    assertEquals(ran.map(_.map(_.answer)), Right(Right(Some(AiRuntime.Ran.Answer("I could not do it")))))

  test("codex: a personal-plan provider, so the host refuses it beyond loopback"):
    assert(CodexRuntime(codexSettings).capabilities.has(AiCapabilities.Feature.PersonalPlan))

  test("opencode: the generated agent and config, isolation env, the schema in the message, the answer parsed"):
    val record = ClaudeCodeKitSuite.Record.named("opencode-ok")
    val trees = generated("opencode-ok")
    val ran = record.ran(Runtime.Opencode, OpencodeOk, step(Some("article-skeptic"), "openai/gpt-5"), trees)
    assertEquals(ran.map(_.map(_.answer)), Right(Right(Some(AiRuntime.Ran.Answer.of(ProbeAnswer)))))
    assertEquals(ran.map(_.map(_.usage)), Right(Right(usage(input = 400L, output = 25L, read = 300L, written = 0L))))
    assertEquals(ran.map(_.map(calls)), Right(Right(Vector("get_source" -> "# X 2020"))))
    val args = record.lines("args")
    assertEquals(args.take(5), Vector("run", "--agent", "article-skeptic", "--format", "json"))
    assertEquals(args(args.indexOf("-m") + 1), "openai/gpt-5")
    val env = record.environment
    assertEquals(env.get("XDG_CONFIG_HOME"), Some(s"${trees.path}/opencode/xdg"))
    assertEquals(env.get("OPENCODE_CONFIG_DIR"), Some(s"${trees.path}/opencode/config"))
    assertEquals(env.get("OPENCODE_DISABLE_CLAUDE_CODE"), Some("1"))
    assertEquals(env.get("OPENCODE_DISABLE_AUTOUPDATE"), Some("1"))
    assertEquals(record.read("cwd").trim, "")
    val stdin = record.read("stdin")
    assert(stdin.startsWith("USER <article>data</article>") && stdin.contains("JSON Schema"), stdin)

  test("opencode: an error event that is a usage limit is the plan's limit; a model without provider/ is refused"):
    assertEquals(
      ClaudeCodeKitSuite.Record
        .named("opencode-limit")
        .ran(
          Runtime.Opencode,
          OpencodeLimit,
          step(Some("article-skeptic"), "openai/gpt-5"),
          generated("opencode-limit")
        ),
      Right(Left(AiFailure.Limited(None)))
    )
    ClaudeCodeKitSuite.Record
      .named("opencode-shape")
      .ran(Runtime.Opencode, OpencodeOk, step(Some("article-skeptic"), "gpt-5"), generated("opencode-shape")) match
      case Right(Left(AiFailure.Unusable(_, reason))) => assert(reason.plain.contains("<provider>/<model>"), reason)
      case other                                      => fail("not refused for its model's shape", clues(other))

  test("the fence around a JSON answer is tolerated; plan limit wording is recognised"):
    assertEquals(CliAnswer("```json\n{\"a\":1}\n```").unfenced, "{\"a\":1}")
    assertEquals(CliAnswer("{\"a\":1}").unfenced, "{\"a\":1}")
    assert(CliAnswer("You've hit your usage limit").saysLimit && !CliAnswer("connection refused").saysLimit)

object CliClientsSuite:
  private object Text extends Newtype[String, Pure]:
    def argument(text: String): Argument = Argument.lift.carried(carry(text))
    def root(text: String): Root = Root.lift.carried(carry(text))

  enum Runtime(val plugin: String, val provider: String) derives CanEqual:
    case Codex extends Runtime("ai-codex", "codex")
    case Opencode extends Runtime("ai-opencode", "opencode")

  val ProbeAnswer: String = """{"citekey":"x2020","title":"X","year":2020}"""

  val Schema: String =
    """{"$schema":"https://json-schema.org/draft/2020-12/schema","type":"object","properties":{"citekey":{"type":"string"},"title":{"type":"string"},"year":{"type":"integer"}},"required":["citekey","title"]}"""

  val StrictSchema: String =
    """{"additionalProperties":false,"required":["citekey","title","year"],"type":"object","properties":{"citekey":{"type":"string"},"title":{"type":"string"},"year":{"type":["integer","null"]}}}"""

  def CodexOk: Vector[String] = Vector(
    """{"type":"thread.started","thread_id":"t1"}""",
    """{"type":"turn.started"}""",
    """{"type":"item.completed","item":{"id":"i1","type":"reasoning","text":"thinking"}}""",
    """{"type":"item.completed","item":{"id":"i2","type":"mcp_tool_call","server":"histmersion","tool":"get_source","arguments":{"citekey":"x2020"},"result":{"content":[{"type":"text","text":"# X 2020"}],"structured_content":null},"error":null,"status":"completed"}}""",
    """{"type":"item.completed","item":{"id":"i3","type":"agent_message","text":"{\"citekey\":\"x2020\",\"title\":\"X\",\"year\":2020}"}}""",
    """{"type":"turn.completed","usage":{"input_tokens":1200,"cached_input_tokens":800,"output_tokens":60,"reasoning_output_tokens":10}}"""
  )

  def CodexLimit: Vector[String] =
    Vector("""{"type":"turn.failed","error":{"message":"You've hit your usage limit. Try again at 9:45 AM."}}""")

  def CodexProse: Vector[String] =
    Vector("""{"type":"item.completed","item":{"id":"i","type":"agent_message","text":"I could not do it"}}""")

  def OpencodeOk: Vector[String] = Vector(
    """{"type":"step_start","timestamp":1,"sessionID":"s","part":{"type":"step-start"}}""",
    """{"type":"tool_use","timestamp":2,"sessionID":"s","part":{"type":"tool","tool":"histmersion_get_source","callID":"c1","state":{"status":"completed","input":{"citekey":"x2020"},"output":"# X 2020"}}}""",
    """{"type":"text","timestamp":3,"sessionID":"s","part":{"type":"text","text":"```json\n{\"citekey\":\"x2020\",\"title\":\"X\",\"year\":2020}\n```"}}""",
    """{"type":"step_finish","timestamp":4,"sessionID":"s","part":{"type":"step-finish","tokens":{"input":100,"output":20,"reasoning":5,"cache":{"read":300,"write":0}},"cost":0.01}}"""
  )

  def OpencodeLimit: Vector[String] = Vector(
    """{"type":"error","error":{"name":"APIError","data":{"message":"Rate limit reached for your ChatGPT plan"}}}"""
  )

  def codexSettings: CodexSettings = CodexSettings(
    AiRun.Path.Generated(AiRun.Path.Below("codex/home")),
    CodexSettings.ApiKey.Removed,
    Plugin.Failure.Seconds(30L)
  )

  def usage(input: Long, output: Long, read: Long, written: Long): AiUsage =
    AiUsage(
      input = AiUsage.Tokens.of(input),
      output = AiUsage.Tokens.of(output),
      cacheRead = AiUsage.Tokens.of(read),
      cacheWrite = AiUsage.Tokens.of(written),
      reasoning = AiUsage.Tokens(0L)
    )

  def calls(ran: AiRuntime.Ran): Vector[(String, String)] = ran.conversation.collect {
    case AiMessage.ToolResult(_, tool, output) => tool.plain -> output.plain
  }

  def step(role: Option[String], model: String): AiRuntime.Step =
    AiRuntime.Step(
      AiTurn.Request.Model.of(model),
      AiTurn.Request.System("SYSTEM"),
      AiMessage.Text("USER <article>data</article>"),
      AiTurn.Request.Answer(AiTurn.Request.Answer.Schema.of(Schema), None),
      AiTurn.Request.MaxTokens(500),
      AiTurn.Request.MaxIterations(3),
      role.map(AiRuntime.Step.Role.of),
      offered = Vector(AiTool.Name("get_source")),
      known = Vector(AiTool.Name("get_source")),
      builtins = Vector.empty,
      Some(
        AiRuntime.Step.Mcp(
          AiRuntime.Step.Mcp.Server("histmersion"),
          Http.Url("http://127.0.0.1:18000/mcp/agent"),
          AiRuntime.Step.Mcp.Token("hmrt_1")
        )
      ),
      None
    )

  def generated(name: String): ClaudeCodeKitSuite.Record =
    val trees = ClaudeCodeKitSuite.Record.named(s"$name-trees")
    trees.wrote(name = "codex/home/config.toml", text = "")
    trees.wrote(name = "codex/home/article-skeptic.config.toml", text = "profile")
    trees.wrote(name = "opencode/xdg/opencode/opencode.json", text = "{}")
    trees.wrote(name = "opencode/config/opencode.json", text = "{}")
    trees.wrote(name = "opencode/config/agents/article-skeptic.md", text = "agent")
    trees

  def wrapper(record: ClaudeCodeKitSuite.Record): String = wrapper(record, ClaudeCodeKitSuite.script)

  def wrapper(record: ClaudeCodeKitSuite.Record, fake: String): String =
    record.wrote(
      name = "fake-wrapper",
      text = s"""#!/bin/bash
                |export FAKE_RECORD="${record.path}" FAKE_STREAM="${record.path}/stream.jsonl"
                |exec "$fake" "$$@"
                |""".stripMargin
    )
    val path = s"${record.path}/fake-wrapper"
    val _ = Processes
      .launching(Map(Tool("chmod") -> Run.Limits(Run.Time(5000L), Run.Output(4096), Run.Grace(500L))))
      .session(Tool("chmod"))(summon[ProcessSession].run(Vector(Argument("+x"), Text.argument(path))))
    path

  extension (record: ClaudeCodeKitSuite.Record)
    def ran(
        runtime: Runtime,
        stream: Vector[String],
        request: AiRuntime.Step,
        trees: ClaudeCodeKitSuite.Record
    ): Either[Problems, Either[AiFailure, AiRuntime.Ran]] =
      record.wrote(name = "stream.jsonl", text = stream.mkString("\n"))
      val command = wrapper(record)
      val block = runtime match
        case Runtime.Codex =>
          s"""histmersion.agents.providers.codex {
             |  command = "$command"
             |  home = ""
             |  use-api-key = false
             |  timeout-seconds = 10
             |}""".stripMargin
        case Runtime.Opencode =>
          s"""histmersion.agents.providers.opencode {
             |  command = "$command"
             |  timeout-seconds = 10
             |  chatgpt-login = true
             |}""".stripMargin
      PluginHarness
        .run(
          Plugin.Info.Id.of(runtime.plugin),
          PluginHarness.Block.lift.carried(Settings.Text("")),
          HttpMode.offline,
          PluginHarness.Site(
            Map.empty,
            Clock.fixed(Instant.parse("2026-12-19T06:00:00Z"), ZoneOffset.UTC),
            Duration.ofSeconds(60),
            ClaudeCodeKitSuite.loader,
            PluginHarness.Host.of(block),
            CopyLimit(1048576L)
          )
        )(harness =>
          harness.step(
            Registry.Id.of(runtime.provider),
            request,
            PluginHarness.Runtimes(
              Some(Text.root(trees.path)),
              Text.root(record.path),
              GrantedAiRun
                .Bounds(Run.Output(1048576), Run.Output(4000), Run.Grace(2000L), Run.Grace(2000L), Vector.empty)
            )
          )
        )
        .flatten
