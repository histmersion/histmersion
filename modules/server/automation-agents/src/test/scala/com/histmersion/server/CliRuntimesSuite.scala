package com.histmersion
package server

import config.plugins.{PluginHostConfig, PluginsConfig}
import config.settings.Layers
import domain.automation.models.{
  Answer,
  CodexHome,
  CodexRetention,
  JsonAnswer,
  Message,
  ModelClients,
  ModelRef,
  ModelStep,
  ModelTurn,
  PluginModelClients,
  ToolLoop
}
import domain.kernel.entity.IdSource
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.http.Http
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{GrantedAiRun, Guarded, HeldHomes, PluginLog}
import util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Run, Tool}
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}

import hearth.kindlings.jsoniterjson.Json as Document
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

final class CliRuntimesSuite extends FunSuite:
  import CliRuntimesSuite.*

  private val guarded = Guarded(Duration.ofSeconds(30L), TestDefaults.clock, ProviderCalled.Journal.none)

  private def generation(settings: String)(using outbound: Http^): PluginSet =
    val layers = Layers
      .of(AiProvidersSuite.reference + "\n" + settings, Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val host = PluginHostConfig.settings(layers.resolved).fold(problems => fail(problems.toString), identity)
    PluginHost(
      guarded,
      PluginLog(_, (_, _) => ()),
      outbound,
      Processes.launching(host.bounds),
      IdSource.counting(TestDefaults.clock.instant())
    ).generation(
      guarded.discover(getClass.getClassLoader),
      PluginsConfig.of(layers.resolved, Map.empty),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )

  private def unbounded(using outbound: Http^): PluginModelClients^ =
    PluginModelClients(Live.fixed(generation("")), guarded, outbound, PluginModelClients.Listening.Loopback, None)

  private def ran(runtime: Runtime, after: CodexHome^ => Unit)(using
      outbound: Http^
  ): Either[String, ToolLoop.Result[Document]] =
    val passes: AtomicReference[Vector[CodexRetention.Pass]] = AtomicReference(Vector.empty)
    val vacuums: AtomicReference[Vector[Vector[Argument]]] = AtomicReference(Vector.empty)
    ran(runtime, passes, vacuums, after)

  private def ran(
      runtime: Runtime,
      passes: AtomicReference[Vector[CodexRetention.Pass]],
      vacuums: AtomicReference[Vector[Vector[Argument]]],
      after: CodexHome^ => Unit
  )(using outbound: Http^): Either[String, ToolLoop.Result[Document]] =
    val place = Place.named(runtime.provider)
    val script = place.script(runtime)
    val set = generation(s"""histmersion.agents.providers.${runtime.provider}.command = "$script"""")
    val vacuum = new CodexHome.Launcher:
      def launching(limits: Map[Tool, Run.Limits]): Processes =
        Processes.scripted { (_, arguments) =>
          val _ = vacuums.updateAndGet(_ :+ arguments)
          Right(Ran(ExitCode.Success, Content.utf8("")))
        }
    val runtimes = PluginModelClients.Runtimes(
      Processes.launching(Map.empty),
      trees = place.trees,
      home = place.root,
      bounds = bounds,
      codex = CodexHome(
        HeldHomes.Home(Location.CodexSessions, place.trees / Key("codex/home")),
        Live.fixed(retention),
        vacuum,
        TestDefaults.clock,
        pass => { val _ = passes.updateAndGet(_ :+ pass) }
      )
    )
    val result =
      PluginModelClients(Live.fixed(set), guarded, outbound, PluginModelClients.Listening.Loopback, Some(runtimes))
        .client(runtime.ref)
        .flatMap(client =>
          ToolLoop(step, (_: Message.Call) => Message.Text("{}"), ToolLoop.Decider.never).run(client, whole)
        )
        .left
        .map(_.toVector.map(problem => AgentsAnswers().wire(problem).text.shown).mkString("; "))
    after(runtimes.codex)
    result

  test("a chain's claude-code model runs one whole step through the plugin, and the answer is decoded"):
    Http.open(AiProvidersSuite.client) {
      val result = ran(Runtime.ClaudeCode, after = _ => ()).fold(fail(_), identity)
      assertEquals(result.finish, ToolLoop.Finish.Answered)
      assert(result.answer.isRight, result.answer.toString)
      assertEquals(result.servedBy, Vector(ModelTurn.ServedBy("claude-sonnet-scripted")))
      assertEquals(Place.named(Runtime.ClaudeCode.provider).recorded, "Classify the source.")
    }

  test("a chain's codex model runs one whole step: its tool call is recorded and the answer decoded"):
    Http.open(AiProvidersSuite.client) {
      val result = ran(Runtime.Codex, after = _ => ()).fold(fail(_), identity)
      assertEquals(result.finish, ToolLoop.Finish.Answered)
      assert(result.answer.isRight, result.answer.toString)
      assertEquals(result.ran.map(_.output), Vector(Message.Text("# X 2020")))
      assertEquals(result.servedBy, Vector(ModelTurn.ServedBy("gpt-5.6")))
      assertEquals(Place.named(Runtime.Codex.provider).recorded, "Classify the source.")
    }

  test("a codex answer precedes the background pass that deletes old transcripts and vacuums its SQLite"):
    Http.open(AiProvidersSuite.client) {
      val place = Place.named(Runtime.Codex.provider)
      val old = Key("trees/codex/home/sessions/2026/08/01/rollout-old.jsonl")
      val recent = Key("trees/codex/home/sessions/2026/12/04/rollout-new.jsonl")
      Vector(old -> 60L, recent -> 1L, Key("trees/codex/home/state_5.sqlite") -> 400L).foreach((key, days) =>
        place.files
          .write(key, Content.utf8("x" * 100))
          .flatMap(_ => place.files.touch(key, TestDefaults.clock.instant().minus(Duration.ofDays(days))))
          .fold(problems => fail(problems.toString), identity)
      )
      val passes = AtomicReference(Vector.empty[CodexRetention.Pass])
      val vacuums = AtomicReference(Vector.empty[Vector[Argument]])
      assert(
        ran(
          Runtime.Codex,
          passes,
          vacuums,
          home =>
            assert(place.files.exists(old) && place.files.exists(recent))
            assertEquals(passes.get(), Vector.empty)
            assertEquals(vacuums.get(), Vector.empty)
            home.tick()
        ).isRight
      )
      assert(!place.files.exists(old) && place.files.exists(recent))
      assert(!place.files.exists(Key("trees/codex/home/sessions/2026/08")), "the emptied month folder is gone")
      assertEquals(
        vacuums.get(),
        Vector(
          Vector(
            Text.argument(Text.shown(place.files.path(Key("trees/codex/home/state_5.sqlite")))),
            Argument("VACUUM;")
          )
        )
      )
      assert(passes.get().map(_.summary.shown).headOption.exists(_.startsWith("1 transcript deleted")), passes.get())
    }

  test("a chain's opencode model runs one whole step with the schema in its message"):
    Http.open(AiProvidersSuite.client) {
      val result = ran(Runtime.Opencode, after = _ => ()).fold(fail(_), identity)
      assertEquals(result.finish, ToolLoop.Finish.Answered)
      assert(result.answer.isRight, result.answer.toString)
      val stdin = Place.named(Runtime.Opencode.provider).recorded
      assert(stdin.startsWith("Classify the source.") && stdin.contains("JSON Schema"), stdin)
    }

  test("a runtime with no host bounds is refused by name, and it answers no single turn"):
    Http.open(AiProvidersSuite.client) {
      val claude = ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet"))
      assertEquals(
        unbounded.client(claude).left.map(_.toVector),
        Left(
          Vector(
            ModelClients.Problem
              .Failed(claude, ModelClients.Failure.Unset(ModelClients.Setting("plugin-host.runtimes")))
          )
        )
      )
    }

object CliRuntimesSuite:
  private object Text extends Newtype[String, Pure]:
    def key(text: String): Key = Key.lift.parsed(carry(text)).getOrElse(Key.Root)
    def argument(text: String): Argument = Argument.lift.carried(carry(text))
    def shown(root: Root): String = unwrap(lift.carried(root))

  enum Runtime(val provider: String, val ref: ModelRef) derives CanEqual:
    case ClaudeCode extends Runtime("claude-code", ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet")))
    case Codex extends Runtime("codex", ModelRef(ModelRef.Provider("codex"), ModelRef.Model("gpt-5.6")))
    case Opencode extends Runtime("opencode", ModelRef(ModelRef.Provider("opencode"), ModelRef.Model("openai/gpt-5")))

  def retention: CodexRetention =
    CodexRetention(
      CodexRetention.Days(14),
      CodexRetention.Vacuum.On,
      CodexRetention.Hours(24),
      Tool("sqlite3"),
      Run.Limits(Run.Time(5000L), Run.Output(4096), Run.Grace(500L))
    )

  def bounds: GrantedAiRun.Bounds =
    GrantedAiRun.Bounds(Run.Output(1048576), Run.Output(4000), Run.Grace(2000L), Run.Grace(2000L), Vector.empty)

  def whole: ModelStep =
    ModelStep(Some(ModelStep.Role("probe")), Vector.empty, Vector.empty, None, None)

  def step: ToolLoop.Step[Document] =
    ToolLoop.Step(
      system = ToolLoop.System("Answer with JSON only."),
      prompt = Message.Text("Classify the source."),
      tools = Vector.empty,
      answer = JsonAnswer.of[Document](
        Answer.Shape(Answer.Schema("""{"type":"object","required":["citekey","title"]}"""), None)
      )(using JsonCodec.jsonValueCodec),
      maxIterations = ToolLoop.Iteration(3),
      maxTokens = ToolLoop.MaxTokens(1000)
    )

  def stream(runtime: Runtime): Vector[String] = runtime match
    case Runtime.ClaudeCode =>
      Vector(
        """{"type":"system","subtype":"init","model":"claude-sonnet-scripted","mcp_servers":[]}""",
        """{"type":"result","subtype":"success","is_error":false,"num_turns":1,"result":"Done.","structured_output":{"citekey":"x2020","title":"X"},"usage":{"input_tokens":10,"output_tokens":5}}"""
      )
    case Runtime.Codex =>
      Vector(
        """{"type":"item.completed","item":{"id":"i2","type":"mcp_tool_call","tool":"get_source","arguments":{"citekey":"x2020"},"result":{"content":[{"type":"text","text":"# X 2020"}]}}}""",
        """{"type":"item.completed","item":{"id":"i3","type":"agent_message","text":"{\"citekey\":\"x2020\",\"title\":\"X\"}"}}""",
        """{"type":"turn.completed","usage":{"input_tokens":120,"cached_input_tokens":80,"output_tokens":6}}"""
      )
    case Runtime.Opencode =>
      Vector(
        """{"type":"text","part":{"type":"text","text":"```json\n{\"citekey\":\"x2020\",\"title\":\"X\"}\n```"}}""",
        """{"type":"step_finish","part":{"type":"step-finish","tokens":{"input":10,"output":2,"reasoning":0,"cache":{"read":0,"write":0}}}}"""
      )

  final case class Place(files: Files^):
    def root: Root = files.path(Key.Root)
    def trees: Root = files.path(Key("trees"))
    def recorded: String = files.read(Key("stdin")).fold(_ => "", _.text)

    def script(runtime: Runtime): String =
      Vector(
        "trees/codex/home/config.toml" -> "",
        "trees/codex/home/probe.config.toml" -> "profile",
        "trees/opencode/config/agents/probe.md" -> "agent",
        "trees/opencode/xdg/opencode/opencode.json" -> "{}"
      ).foreach((name, text) =>
        files
          .write(Text.key(name), Content.utf8(text))
          .fold(problems => throw IllegalStateException(problems.toString), identity)
      )
      val _ = files.write(
        Key("fake"),
        Content.utf8(
          s"""#!/bin/bash
             |cat > "${Text.shown(files.path(Key("stdin")))}"
             |cat <<'STREAM'
             |${stream(runtime).mkString("\n")}
             |STREAM
             |""".stripMargin
        )
      )
      val _ = Processes
        .launching(Map(Tool("chmod") -> Run.Limits(Run.Time(5000L), Run.Output(4096), Run.Grace(500L))))
        .session(Tool("chmod"))(
          summon[ProcessSession].run(Vector(Argument("+x"), Text.argument(Text.shown(files.path(Key("fake"))))))
        )
      Text.shown(files.path(Key("fake")))

  object Place:
    def named(name: String): Place^ =
      Files.mount(Location.Scratch, Root("target/cli-runtimes") / Text.key(name)) match
        case Right(files)   => Place(files)
        case Left(problems) => throw IllegalStateException(problems.toString)
