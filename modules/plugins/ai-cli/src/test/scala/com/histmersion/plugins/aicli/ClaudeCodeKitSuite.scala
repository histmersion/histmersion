package com.histmersion
package plugins.aicli

import domain.kernel.problem.Problems
import kernel.Newtype
import plugin.api.{AiFailure, AiRuntime, Plugin, Registry, Settings}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.CopyLimit
import util.plugins.guard.GrantedAiRun
import util.process.{Argument, Processes, ProcessSession, Run, Tool}
import util.storage.{Content, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.io.Source

final class ClaudeCodeKitSuite extends FunSuite:
  import ClaudeCodeKitSuite.*

  test("a step runs the program its command setting names: arguments, input, environment, an empty work folder"):
    val record = Record.named("plain")
    val answer = record.stepped(Fake.answering, ClaudeCodeSuite.step(ClaudeCodeSuite.offered, None), None)
    assertEquals(
      answer.map(_.map(_.answer)),
      Right(Right(Some(AiRuntime.Ran.Answer("""{"citekey":"x2020","title":"X","year":2020}"""))))
    )
    assertEquals(answer.map(_.map(_.finish)), Right(Right(AiRuntime.Finish.Answered)))
    val args = record.lines("args")
    assertEquals(args.take(1), Vector("-p"))
    assertEquals(
      args(args.indexOf("--allowedTools") + 1),
      "mcp__histmersion__get_source,mcp__histmersion__search,StructuredOutput"
    )
    assertEquals(record.read("stdin"), "the prompt")
    assertEquals(record.read("system.md"), "You are the skeptic.")
    assertEquals(
      record.read("mcp.json"),
      """{"mcpServers":{"histmersion":{"type":"http","url":"http://127.0.0.1:18000/mcp/agent","headers":{"Authorization":"Bearer hmrt_1"}}}}"""
    )
    val env = record.environment
    assertEquals(env.get("HISTMERSION_RUN_TOKEN"), Some("hmrt_1"))
    assertEquals(env.get("HISTMERSION_QUOTA_URL"), Some("http://h/api/agents/quota/claude"))
    assertEquals(env.get("CLAUDE_CODE_MAX_OUTPUT_TOKENS"), Some("2048"))
    assertEquals(env.get("ENABLE_CLAUDEAI_MCP_SERVERS"), Some("false"))
    assertEquals(env.get("ANTHROPIC_API_KEY"), Some("<unset>"))
    assertEquals(env.get("CLAUDE_CODE_DISABLE_ARTIFACT"), Some("1"))
    assertEquals(record.read("cwd").trim, "", "the work folder holds no project file")

  test("with a generated tree for the role, the step runs as the headless plugin's agent with its role settings"):
    val record = Record.named("generated")
    val trees = Record.named("trees")
    trees.wrote(name = "claude-code/headless/agents/article-skeptic.md", text = "agent")
    trees.wrote(name = "claude-code/roles/article-skeptic/settings.json", text = "{}")
    val answer =
      record.stepped(
        Fake.answering,
        ClaudeCodeSuite.step(ClaudeCodeSuite.offered, Some("article-skeptic")),
        Some(trees)
      )
    assert(answer.exists(_.isRight), answer)
    val args = record.lines("args")
    assertEquals(args(args.indexOf("--plugin-dir") + 1), s"${trees.path}/claude-code/headless")
    assertEquals(args(args.indexOf("--agent") + 1), "histmersion-agents:article-skeptic")
    assertEquals(
      args(args.indexOf("--settings") + 1),
      s"${trees.path}/claude-code/roles/article-skeptic/settings.json"
    )
    assert(!args.contains("--system-prompt-file"))

  test("a program that does not exist is not started, and the failure says how to set it"):
    Record.named("missing").stepped(Fake.missing, ClaudeCodeSuite.step(ClaudeCodeSuite.offered, None), None) match
      case Right(Left(AiFailure.Unlaunched(command, reason))) =>
        assertEquals(command, Settings.Key("agents.providers.claude-code.command"))
        assert(reason.plain.contains("HISTMERSION_AGENTS_CLAUDE_COMMAND"), reason)
      case other => fail("not refused as unlaunched", clues(other))

  test("an unset command starts nothing"):
    assertEquals(
      Record.named("unset").stepped(Fake.unset, ClaudeCodeSuite.step(ClaudeCodeSuite.offered, None), None),
      Right(Left(AiFailure.Unset(Settings.Key("agents.providers.claude-code.command"))))
    )

  test("a program past its time is killed and the step overran"):
    assertEquals(
      Record.named("overran").stepped(Fake.sleeping, ClaudeCodeSuite.step(ClaudeCodeSuite.offered, None), None),
      Right(Left(AiFailure.Overran(Settings.Key("agents.providers.claude-code.command"), Plugin.Failure.Seconds(1L))))
    )

object ClaudeCodeKitSuite:
  private object Text extends Newtype[String, Pure]:
    def root(text: String): Root = Root.lift.carried(carry(text))
    def key(text: String): Key = Key.lift.parsed(carry(text)).getOrElse(Key.Root)
    def shown(root: Root): String = unwrap(lift.carried(root))
    def argument(text: String): Argument = Argument.lift.carried(carry(text))

  def loader: ClassLoader = classOf[ClaudeCodeKitSuite].getClassLoader

  def base: Files =
    Files
      .mount(Location.Scratch, Root("target/aicli-kit"))
      .fold(problems => throw IllegalStateException(problems.head.toString), identity)

  def script: String = installed("fake-cli")

  def appServer: String = installed("fake-app-server")

  private def installed(name: String): String =
    val files = base
    val source = Source.fromResource(s"aicli/$name", loader)
    val text = try source.mkString
    finally source.close()
    val _ = files.write(Text.key(name), Content.utf8(text))
    val path = Text.shown(files.path(Text.key(name)))
    val _ = Processes
      .launching(Map(Tool("chmod") -> Run.Limits(Run.Time(5000L), Run.Output(4096), Run.Grace(500L))))
      .session(Tool("chmod"))(summon[ProcessSession].run(Vector(Argument("+x"), Text.argument(path))))
    path

  final case class Fake(command: String, timeout: Int, sleep: String)

  object Fake:
    def answering: Fake = Fake(command = script, timeout = 10, sleep = "")
    def missing: Fake = Fake(command = "/nonexistent/histmersion-no-claude", timeout = 10, sleep = "")
    def unset: Fake = Fake(command = "", timeout = 10, sleep = "")
    def sleeping: Fake = Fake(command = script, timeout = 1, sleep = "30")

  final case class Record(path: String):
    def files: Files =
      Files
        .mount(Location.Scratch, Text.root(path))
        .fold(problems => throw IllegalStateException(problems.head.toString), identity)

    def read(name: String): String = files.read(Text.key(name)).fold(_ => "", _.text)

    def lines(name: String): Vector[String] = read(name).linesIterator.toVector

    def wrote(name: String, text: String): Unit =
      val _ = files.write(Text.key(name), Content.utf8(text))

    def removed(name: String): Unit =
      val _ = files.delete(Text.key(name))

    def environment: Map[String, String] =
      lines("env").flatMap { line =>
        line.split("=", 2).toVector match
          case Vector(name, value) => Some(name -> value)
          case _                   => None
      }.toMap

    def stepped(
        fake: Fake,
        request: AiRuntime.Step,
        trees: Option[Record]
    ): Either[Problems, Either[AiFailure, AiRuntime.Ran]] =
      wrote(
        name = "stream.jsonl",
        text = Vector(
          ClaudeCodeSuite.Init,
          ClaudeCodeSuite.Turn1,
          ClaudeCodeSuite.Tool1,
          ClaudeCodeSuite.Turn2,
          ClaudeCodeSuite.Success
        ).mkString("\n")
      )
      val block =
        s"""histmersion.agents.providers.claude-code {
           |  command = "${fake.command}"
           |  config-dir = ""
           |  extra-args = ""
           |  use-api-key = false
           |  allow-non-loopback = false
           |  timeout-seconds = ${fake.timeout}
           |  disable-slash-commands = true
           |  env {
           |    FAKE_RECORD = "$path"
           |    FAKE_STREAM = "$path/stream.jsonl"
           |    FAKE_SLEEP = "${fake.sleep}"
           |    CLAUDE_CODE_DISABLE_ARTIFACT = "1"
           |  }
           |}""".stripMargin
      PluginHarness
        .run(
          Plugin.Info.Id("ai-claude-code"),
          PluginHarness.Block.lift.carried(Settings.Text("")),
          HttpMode.offline,
          PluginHarness.Site(
            Map.empty,
            Clock.fixed(Instant.parse("2026-12-19T06:00:00Z"), ZoneOffset.UTC),
            Duration.ofSeconds(60),
            loader,
            PluginHarness.Host.of(block),
            CopyLimit(1048576L)
          )
        )(harness =>
          harness.step(
            Registry.Id("claude-code"),
            request,
            PluginHarness.Runtimes(
              trees.map(tree => Text.root(tree.path)),
              Text.root(path),
              GrantedAiRun
                .Bounds(Run.Output(1048576), Run.Output(4000), Run.Grace(2000L), Run.Grace(2000L), Vector.empty)
            )
          )
        )
        .flatten

  object Record:
    def named(name: String): Record =
      val record = Record(s"${Text.shown(base.path(Key.Root))}/kit-$name")
      val _ = record.files
      record
